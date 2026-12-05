package it.unina.picus.richieste.api;

/**
 * L'invio è stato rifiutato e nessuna richiesta della OPT ha lo stesso riferimento di invio: il client può
 * considerare la richiesta non creata. Nasce quando la descrizione non può essere oscurata (vedi
 * {@link OscuramentoNonDisponibileException}).
 *
 * <p>Il rifiuto chiude il riferimento: anche un tentativo con lo stesso riferimento ancora in corso non potrà più
 * registrare la richiesta, e lo stesso riferimento riceve di nuovo questo rifiuto. Per riprovare serve un riferimento
 * nuovo.</p>
 */
public class RichiestaNonRegistrataException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** Crea l'eccezione senza causa né traccia dello stack, come {@link OscuramentoNonDisponibileException}. */
    public RichiestaNonRegistrataException() {
        super("Richiesta non registrata: descrizione non oscurabile", null, false, false);
    }
}
