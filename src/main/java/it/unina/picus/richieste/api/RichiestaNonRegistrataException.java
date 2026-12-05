package it.unina.picus.richieste.api;

/**
 * L'invio è stato rifiutato prima di qualsiasi scrittura e la OPT non ha richieste registrate con lo stesso
 * riferimento di invio: il client può considerare la richiesta non creata. Nasce quando la descrizione non può essere
 * oscurata (vedi {@link OscuramentoNonDisponibileException}).
 *
 * <p>Un tentativo concorrente con lo stesso riferimento, ancora in corso, non è visibile: il client non ripete
 * l'invio finché il tentativo precedente non ha risposto.</p>
 */
public class RichiestaNonRegistrataException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** Crea l'eccezione senza causa né traccia dello stack, come {@link OscuramentoNonDisponibileException}. */
    public RichiestaNonRegistrataException() {
        super("Richiesta non registrata: descrizione non oscurabile", null, false, false);
    }
}
