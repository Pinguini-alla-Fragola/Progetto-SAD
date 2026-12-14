package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.Optional;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoNonEseguibileException;
import it.unina.picus.shared.OraDiRoma;

/** Argomenti {@code anno} e {@code trimestre} degli strumenti del monitoraggio. */
final class Trimestri {

    static final String ANNO = "anno";
    static final String TRIMESTRE = "trimestre";
    private static final int ANNO_MINIMO = 2000;
    private static final int ANNO_MASSIMO = 2100;

    private Trimestri() {
    }

    /**
     * Un trimestre scelto.
     *
     * @param anno anno
     * @param numero numero del trimestre, da 1 a 4
     */
    record Scelta(int anno, int numero) {
    }

    /** Aggiunge allo schema anno e trimestre, facoltativi. */
    static SchemaArgomenti argomenti(SchemaArgomenti schema) {
        return schema.intero(ANNO, "Anno del trimestre; senza anno e trimestre vale l'ultimo trimestre concluso.",
                ANNO_MINIMO, ANNO_MASSIMO).intero(TRIMESTRE, "Numero del trimestre, da 1 a 4.", 1, 4);
    }

    /**
     * @param argomenti argomenti della chiamata
     * @return anno e trimestre indicati; vuoto se mancano entrambi
     */
    static Optional<Scelta> scelto(ArgomentiStrumento argomenti) {
        int anno = argomenti.intero(ANNO, ANNO_MINIMO, ANNO_MASSIMO, 0);
        int trimestre = argomenti.intero(TRIMESTRE, 1, 4, 0);
        if (anno == 0 && trimestre == 0) {
            return Optional.empty();
        }
        if (anno == 0 || trimestre == 0) {
            throw new StrumentoNonEseguibileException("Indica sia l'anno sia il trimestre, oppure nessuno dei due.");
        }
        return Optional.of(new Scelta(anno, trimestre));
    }

    /**
     * @param argomenti argomenti della chiamata
     * @param clock orologio
     * @return anno e trimestre indicati, oppure l'ultimo trimestre concluso a Roma
     */
    static Scelta sceltoOUltimo(ArgomentiStrumento argomenti, Clock clock) {
        return scelto(argomenti).orElseGet(() -> {
            LocalDate oggi = LocalDate.now(clock.withZone(OraDiRoma.FUSO));
            int numero = oggi.get(IsoFields.QUARTER_OF_YEAR);
            return numero == 1 ? new Scelta(oggi.getYear() - 1, 4) : new Scelta(oggi.getYear(), numero - 1);
        });
    }
}
