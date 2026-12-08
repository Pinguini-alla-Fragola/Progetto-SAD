package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Dati dell'operatore che la scheda copia dall'account al momento dell'invio: il client non li manda e una modifica
 * successiva del profilo non cambia le schede già inviate.
 *
 * @param nome nome
 * @param cognome cognome
 * @param codiceFiscale codice fiscale registrato con l'account
 */
public record Anagrafica(String nome, String cognome, String codiceFiscale) {}
