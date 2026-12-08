package it.unina.picus.aggiornamenti.interno.applicazione;

import java.util.Objects;
import java.util.UUID;

import it.unina.picus.aggiornamenti.api.Argomento;

/**
 * Un evento del flusso: {@code pronto} all'apertura, {@code battito} per dire che il flusso è vivo, oppure il segnale
 * di un argomento con l'identificativo della risorsa cambiata.
 *
 * @param evento nome dell'evento SSE
 * @param risorsaId risorsa cambiata; {@code null} per gli eventi tecnici e per i segnali su tutto l'argomento
 */
public record Messaggio(String evento, UUID risorsaId) {

    static final Messaggio PRONTO = new Messaggio("pronto", null);
    static final Messaggio BATTITO = new Messaggio("battito", null);

    /**
     * Controlla che l'evento abbia un nome.
     *
     * @throws NullPointerException se manca il nome dell'evento
     */
    public Messaggio {
        Objects.requireNonNull(evento, "evento");
    }

    static Messaggio segnale(Argomento argomento, UUID risorsaId) {
        return new Messaggio(argomento.evento(), risorsaId);
    }
}
