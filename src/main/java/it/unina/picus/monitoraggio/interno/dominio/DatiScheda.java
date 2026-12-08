package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;

/**
 * Dati che chi compila la scheda invia al primo invio e a ogni rettifica. L'operatore manda inquadramento, ore e
 * attività; la OPT solo l'attività.
 *
 * @param inquadramento dati di nascita e inquadramento; assente per le OPT
 * @param ore ore prestate nel trimestre, con al massimo due decimali; assenti per le OPT
 * @param attivita numeri dell'attività
 */
public record DatiScheda(Inquadramento inquadramento, BigDecimal ore, Attivita attivita) {}
