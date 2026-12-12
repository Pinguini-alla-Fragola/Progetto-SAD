package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Impostazione del Banco su come si conferma la lettura delle comunicazioni: con il pulsante «Confermo la lettura» o
 * appena chi le riceve le apre. La pagina della comunicazione la legge per sapere se mostrare il pulsante; la conferma
 * resta quella di {@link ServizioConfermaRicezione}, che la pagina chiede da sola all'apertura.
 */
@Service
public class ServizioImpostazioneLettura {
    private static final Logger LOG = LoggerFactory.getLogger(ServizioImpostazioneLettura.class);

    private final ArchivioImpostazioneLettura impostazione;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;

    ServizioImpostazioneLettura(ArchivioImpostazioneLettura impostazione, SegnalazioniApi segnalazioni, Clock clock) {
        this.impostazione = impostazione;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    /**
     * Legge l'impostazione per il Banco.
     *
     * @param attore identità verificata
     * @return impostazione corrente, con la revisione da indicare per cambiarla
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è del Banco
     */
    @Transactional(readOnly = true)
    public ImpostazioneLettura leggi(IdentitaAutenticata attore) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        return impostazione.leggi();
    }

    /**
     * Sceglie come si conferma la lettura, partendo dalla revisione letta. Vale per le aperture successive, anche
     * delle comunicazioni già inviate; le conferme già registrate non cambiano.
     *
     * @param attore identità verificata
     * @param confermaAllApertura {@code true} per confermare la lettura all'apertura, {@code false} per il pulsante
     * @param versioneRecord revisione letta dal Banco
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è del Banco
     * @throws ImpostazioneLetturaCambiataException se un altro utente l'ha cambiata dopo la lettura
     */
    @Transactional
    public void aggiorna(IdentitaAutenticata attore, boolean confermaAllApertura, long versioneRecord) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        if (!impostazione.aggiorna(confermaAllApertura, versioneRecord, attore.accountId(), clock.instant())) {
            throw new ImpostazioneLetturaCambiataException();
        }
        // Le altre schede del Banco aperte sulle impostazioni rileggono la scelta.
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
        LOG.info("Conferma di lettura {} dall'account {}", confermaAllApertura ? "all'apertura" : "con il pulsante",
                attore.accountId());
    }

    /** {@return {@code true} se la lettura si conferma appena chi riceve la comunicazione la apre} */
    @Transactional(readOnly = true)
    public boolean confermaAllApertura() {
        return impostazione.leggi().confermaAllApertura();
    }
}
