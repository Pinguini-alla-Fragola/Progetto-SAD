package it.unina.picus.richieste.api;

/** La richiesta di disponibilità è stata ritirata prima della risposta. */
public class ContattoRitiratoException extends IllegalStateException {
    public ContattoRitiratoException() {
        super("Il Banco ha ritirato il contatto di disponibilità");
    }
}
