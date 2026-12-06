package it.unina.picus.utenze.interno.dominio;

/**
 * Comune italiano, anche soppresso, o Stato estero in cui una persona può essere nata.
 *
 * @param codice codice catastale usato nel codice fiscale
 * @param denominazione nome corrente
 * @param estero vero per uno Stato estero
 */
public record LuogoNascita(String codice, String denominazione, boolean estero) {}
