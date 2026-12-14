package it.unina.picus.agenti.interno.dominio;

import java.util.Arrays;
import java.util.Optional;

/**
 * Ambiti dei token degli assistenti. La lettura serve a ogni strumento; le azioni servono solo agli strumenti che
 * preparano un'azione da confermare in PICUS e si chiedono a parte, quando servono (step-up).
 */
public enum Ambito {
    LETTURA("picus.lettura", "Leggere i dati di lavoro del tuo ruolo"),
    AZIONI("picus.azioni", "Preparare azioni che confermi tu in PICUS");

    private final String valore;
    private final String descrizione;

    Ambito(String valore, String descrizione) {
        this.valore = valore;
        this.descrizione = descrizione;
    }

    /** {@return valore dell'ambito nei token e nelle richieste OAuth} */
    public String valore() {
        return valore;
    }

    /** {@return cosa permette, detto a chi dà il consenso} */
    public String descrizione() {
        return descrizione;
    }

    /**
     * Ambito con il valore indicato.
     *
     * @param valore valore OAuth
     * @return ambito; vuoto se il valore non è un ambito di PICUS
     */
    public static Optional<Ambito> da(String valore) {
        return Arrays.stream(values()).filter(ambito -> ambito.valore.equals(valore)).findFirst();
    }
}
