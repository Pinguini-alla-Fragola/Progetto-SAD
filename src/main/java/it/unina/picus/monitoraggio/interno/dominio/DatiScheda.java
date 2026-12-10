package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;

/**
 * Dati di una scheda, già controllati da {@link RegoleScheda}, del primo invio o di una rettifica. L'operatore ha
 * inquadramento, ore e attività; la OPT solo l'attività.
 *
 * @param inquadramento dati di nascita e inquadramento; assente per le OPT
 * @param ore ore prestate nel trimestre, con al massimo due decimali; assenti per le OPT
 * @param attivita numeri dell'attività
 */
public record DatiScheda(Inquadramento inquadramento, BigDecimal ore, Attivita attivita) {}
