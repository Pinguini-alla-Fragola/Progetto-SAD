package it.unina.picus.aggiornamenti.interno.applicazione;

import java.util.Objects;
import java.util.UUID;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;

/**
 * Un segnale con i suoi destinatari, in attesa del commit o già pronto per l'instradamento.
 *
 * @param argomento cosa rileggere
 * @param risorsaId risorsa cambiata; {@code null} per tutto l'argomento
 * @param destinatari chi lo riceve
 */
record Segnalazione(Argomento argomento, UUID risorsaId, Destinatari destinatari) {

    Segnalazione {
        Objects.requireNonNull(argomento, "argomento");
        Objects.requireNonNull(destinatari, "destinatari");
    }

    Messaggio messaggio() {
        return Messaggio.segnale(argomento, risorsaId);
    }
}
