/**
 * Aggiornamenti in tempo reale (#439): un flusso SSE per scheda porta al browser segnali che dicono cosa rileggere,
 * mai dati. I moduli segnalano con {@link it.unina.picus.aggiornamenti.api.SegnalazioniApi} nella transazione del
 * comando; il segnale parte dopo il commit e solo verso gli account che possono già leggere la risorsa (ADR-011).
 */
package it.unina.picus.aggiornamenti;
