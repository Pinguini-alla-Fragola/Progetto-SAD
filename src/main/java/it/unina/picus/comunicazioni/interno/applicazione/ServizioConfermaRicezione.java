package it.unina.picus.comunicazioni.interno.applicazione;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.OrigineConferma;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RiscontroLettura;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Registra il riscontro di un destinatario sulla comunicazione del Banco, con il modo in cui è arrivato: all'apertura
 * della pagina o con il pulsante. La pagina aperta conferma solo se il Banco chiede ancora la conferma all'apertura;
 * il pulsante conferma sempre. Cambiare l'impostazione dopo non cambia il modo di una conferma già data.
 */
@Service
public class ServizioConfermaRicezione {

    private final ArchivioComunicazioni archivio;
    private final ArchivioAvvisi notifiche;
    private final ArchivioImpostazioneLettura impostazione;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;

    /**
     * Collega il caso d'uso all'archivio dei destinatari e all'orologio dell'applicazione.
     *
     * @param archivio archivio delle comunicazioni, dei destinatari effettivi e dei loro riscontri
     * @param notifiche notifiche in app, da segnare lette con la conferma
     * @param impostazione scelta del Banco su come si conferma la lettura, controllata a ogni conferma all'apertura
     * @param segnalazioni segnali di aggiornamento per i browser collegati
     * @param clock orologio usato per datare il primo riscontro
     */
    public ServizioConfermaRicezione(ArchivioComunicazioni archivio, ArchivioAvvisi notifiche,
            ArchivioImpostazioneLettura impostazione, SegnalazioniApi segnalazioni, Clock clock) {
        this.archivio = archivio;
        this.notifiche = notifiche;
        this.impostazione = impostazione;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    /**
     * Conferma la ricezione per l'account verificato della sessione. La verifica dei destinatari e la registrazione
     * avvengono nella stessa transazione. Un ritento, da qualsiasi origine, restituisce il riscontro già registrato
     * per la coppia comunicazione e destinatario, con il suo istante e il suo modo.
     *
     * <p>Una conferma all'apertura legge la scelta del Banco con un lock fino al commit: se nel frattempo il Banco ha
     * scelto il pulsante, il riscontro resta in attesa e la pagina viene aggiornata. Il pulsante, premuto da chi legge,
     * vale con entrambe le scelte e resta una conferma con il pulsante.
     *
     * @param attore identità verificata della sessione
     * @param comunicazioneId identificativo della comunicazione ricevuta
     * @param origine da dove arriva la conferma: la pagina aperta o il pulsante
     * @return riscontro persistito: istante della prima conferma e modo in cui è arrivata
     * @throws AccessoNegatoException se l'attore non può confermare per la comunicazione indicata
     * @throws ConfermaConPulsanteException se la pagina conferma all'apertura ma il Banco ora chiede il pulsante
     * @throws NullPointerException se manca l'identificativo della comunicazione o l'origine
     */
    @Transactional
    public RiscontroLettura confermaRicezione(IdentitaAutenticata attore, UUID comunicazioneId,
            OrigineConferma origine) {
        RegoleAccessoComunicazione.verificaPossibileDestinatario(attore);
        Objects.requireNonNull(comunicazioneId, "comunicazioneId");
        Objects.requireNonNull(origine, "origine");

        Instant istante = clock.instant();
        boolean allApertura = origine == OrigineConferma.APERTURA;
        boolean ammessa = !allApertura || impostazione.leggiPerConferma().confermaAllApertura();
        // Un'apertura non più ammessa non registra nulla: restituisce solo il riscontro già dato, se c'è.
        RiscontroLettura riscontro = (ammessa
                ? archivio.registraPrimaConferma(comunicazioneId, attore.accountId(), istante, allApertura)
                : archivio.riscontro(comunicazioneId, attore.accountId()))
                .orElseThrow(() -> new AccessoNegatoException("Conferma riservata ai destinatari"));
        if (!riscontro.confermata()) {
            throw new ConfermaConPulsanteException();
        }
        // La conferma dice già che l'ha letta: il contatore delle notifiche non glielo chiede una seconda volta.
        notifiche.segnaLettaComunicazione(comunicazioneId, attore.accountId(), istante);
        // Il Banco vede il riscontro; le altre schede del destinatario vedono la conferma e la notifica letta.
        Destinatari destinatario = Destinatari.account(attore.accountId());
        segnalazioni.segnala(Argomento.COMUNICAZIONI, comunicazioneId,
                destinatario.e(Destinatari.ruolo(RuoloUtente.BANCO)));
        segnalazioni.segnala(Argomento.NOTIFICHE, null, destinatario);
        return riscontro;
    }
}
