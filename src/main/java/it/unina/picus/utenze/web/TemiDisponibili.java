package it.unina.picus.utenze.web;

import java.util.Arrays;
import java.util.List;

import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Elenco dei temi come lo leggono l'API e la testata delle pagine: codice e nome di ogni tema, nell'ordine
 * dell'enum. Un tema nuovo vi compare da solo, senza cambiare il contratto.
 */
final class TemiDisponibili {

    /** Temi offerti a ogni account. */
    static final List<TemaDisponibile> ELENCO = Arrays.stream(TemaInterfaccia.values())
            .map(tema -> new TemaDisponibile(tema.name(), tema.etichetta()))
            .toList();

    private TemiDisponibili() {
    }

    /**
     * Un tema dell'elenco.
     *
     * @param codice valore da inviare all'API e da scrivere in {@code data-tema}
     * @param etichetta nome mostrato all'utente
     */
    record TemaDisponibile(String codice, String etichetta) {}
}
