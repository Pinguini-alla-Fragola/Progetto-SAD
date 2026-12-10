package it.unina.picus.richieste.interno.dominio;

import java.util.Objects;

/**
 * Passaggio di una pratica da uno stato a un altro, calcolato dallo stato concreto. Il costruttore rifiuta gli archi
 * che il ciclo di vita non prevede ({@link StatoPratica#successori()}): è un errore di programmazione, non un conflitto,
 * e si scopre prima di scrivere.
 *
 * @param prima pratica letta sotto lock
 * @param dopo pratica calcolata dal comando
 */
public record Transizione(RichiestaDiMisura prima, RichiestaDiMisura dopo) {

    /**
     * Verifica che la transizione riguardi una sola pratica e segua un arco previsto.
     *
     * @throws IllegalArgumentException se le due pratiche sono diverse
     * @throws IllegalStateException se il cambio di stato non è un arco del ciclo di vita
     */
    public Transizione {
        Objects.requireNonNull(prima, "prima");
        Objects.requireNonNull(dopo, "dopo");
        if (!prima.id().equals(dopo.id())) {
            throw new IllegalArgumentException("La transizione riguarda una sola pratica");
        }
        if (prima.stato() != dopo.stato() && !prima.statoPratica().successori().contains(dopo.stato())) {
            throw new IllegalStateException("Transizione non prevista: " + prima.stato() + " -> " + dopo.stato());
        }
    }

    /**
     * Transizione tra la pratica letta e quella calcolata dal comando.
     *
     * @param prima pratica letta sotto lock
     * @param dopo pratica calcolata dal comando
     * @return transizione verificata
     */
    public static Transizione tra(RichiestaDiMisura prima, RichiestaDiMisura dopo) {
        return new Transizione(prima, dopo);
    }

    /** {@return se la pratica cambia stato; la ripetizione di un annullamento no} */
    public boolean cambiaStato() {
        return prima.stato() != dopo.stato();
    }
}
