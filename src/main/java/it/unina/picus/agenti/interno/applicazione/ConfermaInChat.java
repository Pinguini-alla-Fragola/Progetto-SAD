package it.unina.picus.agenti.interno.applicazione;

import java.time.Instant;
import java.util.UUID;

/**
 * Azione appena preparata che la persona conferma nella chat: il server MCP chiede la conferma al client e, alla
 * risposta, la esegue o la annulla.
 *
 * @param azione identificativo dell'azione
 * @param strumento strumento che l'ha preparata
 * @param etichetta nome dell'azione
 * @param riepilogo cosa farà, senza dati degli assistiti
 * @param scadeIl istante oltre il quale la risposta non vale più
 */
public record ConfermaInChat(UUID azione, String strumento, String etichetta, String riepilogo, Instant scadeIl) {
}
