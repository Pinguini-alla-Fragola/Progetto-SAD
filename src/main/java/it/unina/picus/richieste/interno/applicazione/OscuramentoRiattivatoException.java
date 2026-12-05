package it.unina.picus.richieste.interno.applicazione;

/**
 * Il Banco ha riattivato l'oscuramento mentre un invio stava per salvare la descrizione in chiaro: la transazione si
 * annulla e {@link InvioConOscuramento} oscura la descrizione prima di registrarla di nuovo.
 */
final class OscuramentoRiattivatoException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    OscuramentoRiattivatoException() {
        super("Oscuramento riattivato durante l'invio", null, false, false);
    }
}
