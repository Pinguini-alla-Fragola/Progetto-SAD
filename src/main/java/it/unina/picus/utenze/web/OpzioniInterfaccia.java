package it.unina.picus.utenze.web;

import java.util.Arrays;
import java.util.List;

import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Temi e aspetti come li leggono l'API e la testata delle pagine: codice e nome di ognuno, nell'ordine degli enum. Un
 * tema o un aspetto nuovo vi compare da solo, senza cambiare il contratto.
 */
final class OpzioniInterfaccia {

    /** Temi offerti a ogni account. */
    static final List<Opzione> TEMI = Arrays.stream(TemaInterfaccia.values())
            .map(tema -> new Opzione(tema.name(), tema.etichetta()))
            .toList();

    /** Aspetti offerti a ogni account, per qualsiasi tema. */
    static final List<Opzione> ASPETTI = Arrays.stream(AspettoInterfaccia.values())
            .map(aspetto -> new Opzione(aspetto.name(), aspetto.etichetta()))
            .toList();

    private OpzioniInterfaccia() {
    }

    /**
     * Un tema o un aspetto dell'elenco.
     *
     * @param codice valore da inviare all'API e da scrivere in {@code data-tema} o {@code data-aspetto}
     * @param etichetta nome mostrato all'utente
     */
    record Opzione(String codice, String etichetta) {}
}
