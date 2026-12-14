package it.unina.picus.utenze.interno.dominio;

import java.util.Map;

/**
 * Errore da correggere in uno o più campi di un modulo: le API rispondono {@code 400} con il messaggio dell'errore e
 * i campi da evidenziare, mai con i valori inseriti.
 */
public interface ErroreDiCampo {

    /** {@return messaggio per campo, nell'ordine del modulo} */
    Map<String, String> campi();
}
