package it.unina.picus.richieste.interno.applicazione;

/**
 * Il Banco ha riattivato l'oscuramento mentre un testo stava per essere salvato in chiaro: la descrizione di un invio,
 * il motivo di un annullamento o le preferenze di una proposta. La transazione si annulla e il decoratore
 * ({@link InvioConOscuramento}, {@link AnnullamentoConOscuramento} o {@link ProposteConOscuramento}) oscura il testo
 * prima di registrarlo di nuovo.
 */
final class OscuramentoRiattivatoException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    OscuramentoRiattivatoException() {
        super("Oscuramento riattivato prima del salvataggio", null, false, false);
    }
}
