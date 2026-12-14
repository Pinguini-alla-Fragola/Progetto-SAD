package it.unina.picus.comunicazioni.interno.applicazione;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.api.DestinatariAvvisi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.EsitoAzioneNotificata;
import it.unina.picus.comunicazioni.api.NotificheAssistentiApi;
import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Consegna in-app atomica con il comando che produce l'evento, nella transazione del modulo chiamante. Le notifiche
 * al Banco vanno a tutti i suoi account attivi. Ogni notifica registrata segnala ai destinatari collegati di rileggere
 * la campanella e fa partire gli avvisi ai dispositivi, dopo il commit.
 */
@Service
@Transactional(readOnly = true)
class ServizioAvvisiOperativi implements AvvisiOperativiApi, AvvisiAnnullamentoApi, NotificheMonitoraggioApi,
        NotificheAssistentiApi {
    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);

    private final ArchivioAvvisi archivio;
    private final Clock clock;
    private final DestinatariAvvisi destinatari;
    private final UtenzeApi utenze;
    private final SegnalazioniApi segnalazioni;
    private final ApplicationEventPublisher eventi;

    ServizioAvvisiOperativi(ArchivioAvvisi archivio, Clock clock, DestinatariAvvisi destinatari, UtenzeApi utenze,
            SegnalazioniApi segnalazioni, ApplicationEventPublisher eventi) {
        this.archivio = archivio;
        this.clock = clock;
        this.destinatari = destinatari;
        this.utenze = utenze;
        this.segnalazioni = segnalazioni;
        this.eventi = eventi;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaDisponibilita(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        var pratica = verificaRiferimenti(richiestaId, contattoId, destinatarioId);
        archivio.registraDisponibilita(pratica, contattoId, destinatarioId, clock.instant());
        segnalaNotifiche(Destinatari.account(destinatarioId));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaRitiro(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        var pratica = verificaRiferimenti(richiestaId, contattoId, destinatarioId);
        archivio.registraRitiro(pratica, contattoId, destinatarioId, clock.instant());
        segnalaNotifiche(Destinatari.account(destinatarioId));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaRispostaTardiva(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        var pratica = verificaRiferimenti(richiestaId, contattoId, destinatarioId);
        archivio.registraRispostaTardiva(pratica, contattoId, destinatarioId, clock.instant());
        segnalaNotifiche(Destinatari.account(destinatarioId));
    }

    /** Un avviso legato a un contatto va al solo destinatario di quel contatto. */
    private RiferimentoPratica verificaRiferimenti(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        if (richiestaId == null || contattoId == null || destinatarioId == null) {
            throw new IllegalArgumentException("Riferimenti dell'avviso obbligatori");
        }
        return destinatari.riferimento(richiestaId, contattoId, destinatarioId).orElseThrow(
                () -> new IllegalArgumentException("Riferimenti dell'avviso non coerenti con il contatto"));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaAnnullamento(RichiestaAnnullata richiesta, Set<UUID> destinatari) {
        var istante = clock.instant();
        for (UUID destinatarioId : destinatari) {
            archivio.registraAnnullamento(richiesta, destinatarioId, istante);
        }
        segnalaNotifiche(Destinatari.account(destinatari));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaRisposta(RiferimentoPratica pratica, boolean disponibile) {
        var tipo = disponibile ? TipoAvviso.RISPOSTA_DISPONIBILE : TipoAvviso.RISPOSTA_NON_DISPONIBILE;
        archivio.registraEsito(tipo, pratica, accountDelBanco(), clock.instant());
        segnalaNotifiche(BANCO);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaRifiuto(RiferimentoPratica pratica, UUID titolareId) {
        archivio.registraEsito(TipoAvviso.RICHIESTA_RIFIUTATA, pratica, Set.of(titolareId), clock.instant());
        segnalaNotifiche(Destinatari.account(titolareId));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaAccordo(RiferimentoPratica pratica, UUID titolareId, UUID erogatoreId) {
        archivio.registraEsito(TipoAvviso.ACCORDO_CONFERMATO, pratica, Set.of(titolareId, erogatoreId),
                clock.instant());
        segnalaNotifiche(Destinatari.account(titolareId, erogatoreId));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaTrattativaAlBanco(EventoTrattativa evento, RiferimentoPratica pratica) {
        archivio.registraEsito(evento.tipo(), pratica, accountDelBanco(), clock.instant());
        segnalaNotifiche(BANCO);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaTrattativaAllErogatore(EventoTrattativa evento, RiferimentoPratica pratica, UUID erogatoreId) {
        archivio.registraEsito(evento.tipo(), pratica, Set.of(erogatoreId), clock.instant());
        segnalaNotifiche(Destinatari.account(erogatoreId));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void notificaSchedeComplete(int anno, int trimestre) {
        if (trimestre < 1 || trimestre > 4) {
            throw new IllegalArgumentException("Trimestre non valido");
        }
        archivio.registraSchedeComplete(anno, trimestre, accountDelBanco(), clock.instant());
        segnalaNotifiche(BANCO);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean notificaPassaggioTrimestre(PassaggioTrimestre passaggio, int anno, int trimestre,
            int progressivo) {
        if (trimestre < 1 || trimestre > 4) {
            throw new IllegalArgumentException("Trimestre non valido");
        }
        if (progressivo < 1) {
            throw new IllegalArgumentException("Progressivo non valido");
        }
        boolean registrato = archivio.registraPassaggioTrimestre(passaggio.tipo(), anno, trimestre, progressivo,
                accountDelBanco(), clock.instant());
        if (registrato) {
            segnalaNotifiche(BANCO);
        }
        return registrato;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void notificaAzione(AzioneDaNotificare azione) {
        if (archivio.registraAzione(azione)) {
            segnalaNotifiche(Destinatari.account(azione.destinatarioId()));
        }
    }

    /** {@inheritDoc} La campanella si aggiorna; nessun nuovo avviso sul telefono. */
    @Override
    @Transactional
    public void concludiAzione(UUID azioneId, EsitoAzioneNotificata esito) {
        UUID destinatario = archivio.concludiAzione(azioneId, esito, clock.instant());
        if (destinatario != null) {
            segnalazioni.segnala(Argomento.NOTIFICHE, null, Destinatari.account(destinatario));
        }
    }

    private void segnalaNotifiche(Destinatari destinatariNotifica) {
        segnalazioni.segnala(Argomento.NOTIFICHE, null, destinatariNotifica);
        eventi.publishEvent(NotificheRegistrate.EVENTO);
    }

    private List<UUID> accountDelBanco() {
        return utenze.elencoAccountAttivi(RuoloUtente.BANCO).stream().map(AccountSintetico::id).toList();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Solo un elenco arrivato al tetto può aver lasciato fuori una richiesta di disponibilità: in quel caso si
     * chiedono al modulo del contatto quelli ancora in attesa di risposta e si aggiungono in testa le loro notifiche
     * mancanti, più vecchie di tutte quelle elencate.</p>
     */
    @Override
    public List<AvvisoOperativo> elencoAvvisiOperativi(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null && attore.ruolo() != null,
                "Identità verificata obbligatoria");
        List<AvvisoOperativo> recenti = archivio.elencoPer(attore.accountId());
        if (recenti.size() < ArchivioAvvisi.MASSIMO_ELENCO) {
            return recenti;
        }
        Set<UUID> mancanti = new HashSet<>(destinatari.contattiInAttesa(attore.accountId()));
        recenti.stream().filter(avviso -> avviso.tipo() == TipoAvviso.RICHIESTA_DISPONIBILITA)
                .map(AvvisoOperativo::contattoId).forEach(mancanti::remove);
        if (mancanti.isEmpty()) {
            return recenti;
        }
        List<AvvisoOperativo> elenco = new ArrayList<>(archivio.richiesteDisponibilita(attore.accountId(), mancanti));
        elenco.addAll(recenti);
        return List.copyOf(elenco);
    }
}
