package it.unina.picus.comunicazioni.interno.applicazione;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Registra il riscontro esplicito di un destinatario sulla comunicazione del Banco. */
@Service
public class ServizioConfermaRicezione {

    private final ArchivioComunicazioni archivio;
    private final ArchivioAvvisi notifiche;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;

    /**
     * Collega il caso d'uso all'archivio dei destinatari e all'orologio dell'applicazione.
     *
     * @param archivio archivio delle comunicazioni, dei destinatari effettivi e dei loro riscontri
     * @param notifiche notifiche in app, da segnare lette con la conferma
     * @param segnalazioni segnali di aggiornamento per i browser collegati
     * @param clock orologio usato per datare il primo riscontro
     */
    public ServizioConfermaRicezione(ArchivioComunicazioni archivio, ArchivioAvvisi notifiche,
            SegnalazioniApi segnalazioni, Clock clock) {
        this.archivio = archivio;
        this.notifiche = notifiche;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    /**
     * Conferma la ricezione per l'account verificato della sessione. La verifica dei
     * destinatari e la registrazione avvengono nella stessa transazione. Un ritento
     * restituisce l'istante già registrato per la coppia comunicazione e destinatario.
     *
     * @param attore identità verificata della sessione
     * @param comunicazioneId identificativo della comunicazione ricevuta
     * @return istante persistito del primo riscontro
     * @throws AccessoNegatoException se l'attore non può confermare per la comunicazione indicata
     * @throws NullPointerException se manca l'identificativo della comunicazione
     */
    @Transactional
    public Instant confermaRicezione(IdentitaAutenticata attore, UUID comunicazioneId) {
        RegoleAccessoComunicazione.verificaPossibileDestinatario(attore);
        Objects.requireNonNull(comunicazioneId, "comunicazioneId");

        Instant istante = clock.instant();
        Instant confermata = archivio.registraPrimaConferma(comunicazioneId, attore.accountId(), istante)
                .orElseThrow(() -> new AccessoNegatoException("Conferma riservata ai destinatari"));
        // La conferma dice già che l'ha letta: il contatore delle notifiche non glielo chiede una seconda volta.
        notifiche.segnaLettaComunicazione(comunicazioneId, attore.accountId(), istante);
        // Il Banco vede il riscontro; le altre schede del destinatario vedono la conferma e la notifica letta.
        Destinatari destinatario = Destinatari.account(attore.accountId());
        segnalazioni.segnala(Argomento.COMUNICAZIONI, comunicazioneId,
                destinatario.e(Destinatari.ruolo(RuoloUtente.BANCO)));
        segnalazioni.segnala(Argomento.NOTIFICHE, null, destinatario);
        return confermata;
    }
}
