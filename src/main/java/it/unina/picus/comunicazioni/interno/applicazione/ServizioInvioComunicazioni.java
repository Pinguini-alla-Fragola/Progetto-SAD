package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.AllegatoRicevuto;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.BozzaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.CampoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.LetturaGruppo;
import it.unina.picus.shared.Errori;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.NuovoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.PlateaDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.RegolaAllegati;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.TestoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.TipoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.ValidatoreComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Coordina i passi dell'invio: permesso, pulizia dei dati, controlli, scelta dei destinatari e registrazione.
 * I controlli sugli allegati, che aprono PDF e immagini, avvengono prima della transazione: la connessione al
 * database serve solo per cercare i destinatari e registrare la comunicazione.
 */
@Service
class ServizioInvioComunicazioni implements InvioComunicazioni {

    private final ValidatoreComunicazione validatore;
    private final DestinatariComunicazione destinatari;
    private final ArchivioComunicazioni archivio;
    private final ArchivioAvvisi notifiche;
    private final CodaAvvisiEmail codaEmail;
    private final SegnalazioniApi segnalazioni;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;
    private final TransactionTemplate scrittura;

    ServizioInvioComunicazioni(ValidatoreComunicazione validatore, DestinatariComunicazione destinatari,
            ArchivioComunicazioni archivio, ArchivioAvvisi notifiche, CodaAvvisiEmail codaEmail,
            SegnalazioniApi segnalazioni, ApplicationEventPublisher eventi, Clock clock,
            PlatformTransactionManager transazioni) {
        this.validatore = validatore;
        this.destinatari = destinatari;
        this.archivio = archivio;
        this.notifiche = notifiche;
        this.codaEmail = codaEmail;
        this.segnalazioni = segnalazioni;
        this.eventi = eventi;
        this.clock = clock;
        this.scrittura = new TransactionTemplate(transazioni);
    }

    @Override
    public ComunicazioneInviata invia(IdentitaAutenticata attore, ComandoInvioComunicazione comando) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        BozzaComunicazione bozza = NormalizzatoreComunicazione.normalizza(comando);
        Errori errori = validatore.verifica(bozza);
        // I destinatari si cercano solo se i campi sono già corretti: con un tipo sconosciuto non c'è chi cercare.
        if (!errori.vuoto()) {
            throw new DatiComunicazioneNonValidiException(errori.perCampo());
        }
        List<NuovoAllegato> allegati = allegati(bozza);
        return scrittura.execute(stato -> registra(attore, bozza, allegati, errori));
    }

    private ComunicazioneInviata registra(IdentitaAutenticata attore, BozzaComunicazione bozza,
            List<NuovoAllegato> allegati, Errori errori) {
        Set<UUID> account = destinatari.risolvi(bozza, errori);
        if (!errori.vuoto()) {
            throw new DatiComunicazioneNonValidiException(errori.perCampo());
        }
        NuovaComunicazione comunicazione = new NuovaComunicazione(UUID.randomUUID(), attore.accountId(),
                bozza.titolo(), bozza.contenuto(), bozza.tipo(), clock.instant(), account, allegati, bozza.genere());
        // Comunicazione, notifiche in app (#383) e avvisi email (#261) nella stessa transazione: o tutti o nessuno.
        archivio.registra(comunicazione);
        notifiche.registraComunicazione(comunicazione.id(), account, comunicazione.genere().tipoNotifica(),
                comunicazione.inviataIl());
        codaEmail.accoda(comunicazione.id(), account, comunicazione.inviataIl());
        eventi.publishEvent(new AvvisiEmailAccodati(comunicazione.id()));
        eventi.publishEvent(NotificheRegistrate.EVENTO);
        // I destinatari ricevono comunicazione e notifica; il Banco vede la comunicazione tra le inviate.
        Destinatari riceventi = Destinatari.account(account);
        segnalazioni.segnala(Argomento.COMUNICAZIONI, comunicazione.id(),
                riceventi.e(Destinatari.ruolo(RuoloUtente.BANCO)));
        segnalazioni.segnala(Argomento.NOTIFICHE, null, riceventi);
        return new ComunicazioneInviata(comunicazione.id(), comunicazione.titolo(), comunicazione.inviataIl(),
                comunicazione.tipo(), comunicazione.destinatari().size());
    }

    @Override
    public TestoComunicazione.Resa anteprima(IdentitaAutenticata attore, String contenuto) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        String testo = NormalizzatoreComunicazione.contenuto(contenuto);
        BozzaComunicazione bozza = new BozzaComunicazione(null, testo, null, Set.of(), LetturaGruppo.LEGGIBILE,
                List.of(), GenereComunicazione.COMUNICAZIONE);
        // Le stesse regole dell'invio; dei loro errori contano solo quelli del testo.
        Errori errori = validatore.verifica(bozza);
        if (errori.contiene(CampoComunicazione.CONTENUTO)) {
            throw new DatiComunicazioneNonValidiException(
                    Map.of(CampoComunicazione.CONTENUTO, errori.perCampo().get(CampoComunicazione.CONTENUTO)));
        }
        return TestoComunicazione.rendi(testo);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountSelezionabile> selezionabili(IdentitaAutenticata attore, String destinatariTipo) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        if (NormalizzatoreComunicazione.testo(destinatariTipo) == null) {
            return destinatari.selezionabili(PlateaDestinatari.TUTTI);
        }
        TipoDestinatari tipo = NormalizzatoreComunicazione.tipo(destinatariTipo);
        if (tipo == null) {
            throw new DatiComunicazioneNonValidiException(
                    Map.of(CampoComunicazione.DESTINATARI_TIPO, "Scegli a chi inviare la comunicazione"));
        }
        return destinatari.selezionabili(PlateaDestinatari.di(tipo));
    }

    /** Gli allegati sono già stati controllati dalle regole: qui si fissa il tipo riconosciuto dal contenuto. */
    private static List<NuovoAllegato> allegati(BozzaComunicazione bozza) {
        return bozza.allegati().stream().map(ServizioInvioComunicazioni::nuovoAllegato).toList();
    }

    private static NuovoAllegato nuovoAllegato(AllegatoRicevuto allegato) {
        TipoAllegato tipo = RegolaAllegati.tipoAmmesso(allegato)
                .orElseThrow(() -> new IllegalStateException("Allegato non verificato"));
        return NuovoAllegato.da(UUID.randomUUID(), allegato, tipo);
    }
}
