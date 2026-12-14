package it.unina.picus.agenti.interno.applicazione;

import java.util.UUID;

/**
 * Azione appena preparata che parte senza conferma: la esegue subito chi esegue gli strumenti.
 *
 * @param azione identificativo dell'azione
 * @param strumento strumento che l'ha preparata
 * @param riepilogo cosa farà
 */
public record AzioneImmediata(UUID azione, String strumento, String riepilogo) {
}
