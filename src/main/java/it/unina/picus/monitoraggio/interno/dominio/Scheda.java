package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Scheda inviata, con i dati della versione in vigore.
 *
 * @param sintesi riferimenti della scheda
 * @param anagrafica anagrafica copiata dall'account all'invio; assente per le OPT
 * @param dati dati dichiarati
 */
public record Scheda(SchedaSintesi sintesi, Anagrafica anagrafica, DatiScheda dati) {}
