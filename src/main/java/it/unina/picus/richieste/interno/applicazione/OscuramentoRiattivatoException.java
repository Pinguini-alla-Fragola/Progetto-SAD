package it.unina.picus.richieste.interno.applicazione;

/**
 * Il Banco ha riattivato l'oscuramento mentre un invio stava per salvare la descrizione in chiaro, o un annullamento il
 * motivo: la transazione si annulla e {@link InvioConOscuramento} o {@link AnnullamentoConOscuramento} oscura il testo
 * prima di registrarlo di nuovo.
 */
final class OscuramentoRiattivatoException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    OscuramentoRiattivatoException() {
        super("Oscuramento riattivato prima del salvataggio", null, false, false);
    }
}
