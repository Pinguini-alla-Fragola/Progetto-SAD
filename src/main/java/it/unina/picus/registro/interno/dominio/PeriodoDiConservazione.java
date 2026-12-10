package it.unina.picus.registro.interno.dominio;

import java.time.Instant;
import it.unina.picus.shared.OraDiRoma;

/**
 * Per quanti mesi il registro conserva le voci. Gli indirizzi IP sono dati personali: il periodo va confermato con il
 * committente (proposta: 6 mesi).
 *
 * @param mesi mesi di conservazione, da 1 a {@value #MESI_MASSIMI}
 */
public record PeriodoDiConservazione(int mesi) {

    /** Dieci anni: oltre, il valore è quasi certamente un errore di configurazione. */
    public static final int MESI_MASSIMI = 120;

    public PeriodoDiConservazione {
        if (mesi < 1 || mesi > MESI_MASSIMI) {
            throw new IllegalArgumentException(
                    "Il registro delle operazioni conserva le voci da 1 a " + MESI_MASSIMI + " mesi, non " + mesi);
        }
    }

    /**
     * Le voci precedenti a questo istante sono scadute: lo stesso giorno e la stessa ora di Roma, {@link #mesi} mesi
     * prima.
     *
     * @param ora istante corrente
     * @return primo istante ancora da conservare
     */
    public Instant limite(Instant ora) {
        return ora.atZone(OraDiRoma.FUSO).minusMonths(mesi).toInstant();
    }
}
