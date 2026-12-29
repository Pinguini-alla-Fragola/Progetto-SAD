package it.unina.picus.monitoraggio.interno.dominio;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Trimestre di rendicontazione: anno tra {@value #ANNO_MINIMO} e {@value #ANNO_MASSIMO}, numero da 1 a 4. Un anno e un
 * trimestre che arrivano dall'esterno diventano un {@code Trimestre} con {@link #leggi}, che indica i campi da
 * correggere.
 *
 * @param anno anno
 * @param numero numero del trimestre nell'anno, da 1 a 4
 */
public record Trimestre(int anno, int numero) implements Comparable<Trimestre> {

    /** Primo anno rendicontabile. */
    public static final int ANNO_MINIMO = 2000;
    /** Ultimo anno rendicontabile. */
    public static final int ANNO_MASSIMO = 2100;

    private static final String NON_CONCLUSO = "Scegli un trimestre già concluso.";
    private static final String NON_COMPILABILE =
            "Si compila solo il trimestre appena concluso: i trimestri precedenti si inviano solo mentre il Banco tiene "
                    + "aperte le rettifiche.";
    private static final List<String> MESI = List.of("GENNAIO - FEBBRAIO - MARZO", "APRILE - MAGGIO - GIUGNO",
            "LUGLIO - AGOSTO - SETTEMBRE", "OTTOBRE - NOVEMBRE - DICEMBRE");

    /**
     * @throws IllegalArgumentException se anno o numero sono fuori intervallo
     */
    public Trimestre {
        if (anno < ANNO_MINIMO || anno > ANNO_MASSIMO || numero < 1 || numero > 4) {
            throw new IllegalArgumentException("Trimestre fuori intervallo");
        }
    }

    /**
     * Legge il trimestre indicato dal client.
     *
     * @param anno anno indicato, anche assente
     * @param numero trimestre indicato, anche assente
     * @return il trimestre
     * @throws DatiSchedaNonValidiException con i campi {@code anno} e {@code trimestre} da correggere
     */
    public static Trimestre leggi(Integer anno, Integer numero) {
        Map<String, String> errori = new LinkedHashMap<>();
        if (anno == null || anno < ANNO_MINIMO || anno > ANNO_MASSIMO) {
            errori.put("anno", "Indica un anno tra " + ANNO_MINIMO + " e " + ANNO_MASSIMO + ".");
        }
        if (numero == null || numero < 1 || numero > 4) {
            errori.put("trimestre", "Indica un trimestre da 1 a 4.");
        }
        if (!errori.isEmpty()) {
            throw new DatiSchedaNonValidiException(errori);
        }
        return new Trimestre(anno, numero);
    }

    /**
     * @param giorno giorno del calendario
     * @return il trimestre che contiene il giorno
     */
    public static Trimestre di(LocalDate giorno) {
        return new Trimestre(giorno.getYear(), giorno.get(IsoFields.QUARTER_OF_YEAR));
    }

    /**
     * @param oggi giorno corrente a Roma
     * @return l'ultimo trimestre già concluso, quello che si rendiconta adesso
     */
    public static Trimestre ultimoConcluso(LocalDate oggi) {
        return di(oggi).precedente();
    }

    /** {@return il trimestre precedente} */
    public Trimestre precedente() {
        return numero == 1 ? new Trimestre(anno - 1, 4) : new Trimestre(anno, numero - 1);
    }

    /** {@return il primo trimestre rendicontabile} */
    public static Trimestre primo() {
        return new Trimestre(ANNO_MINIMO, 1);
    }

    /**
     * @param oggi giorno corrente a Roma
     * @return questo trimestre, se è già concluso
     * @throws DatiSchedaNonValidiException sul campo {@code trimestre} se non è ancora concluso
     */
    public Trimestre verificaConcluso(LocalDate oggi) {
        if (!concluso(oggi)) {
            throw new DatiSchedaNonValidiException(NON_CONCLUSO, Map.of("trimestre", NON_CONCLUSO));
        }
        return this;
    }

    /**
     * Fuori dalle rettifiche il solo trimestre che si invia per la prima volta è l'ultimo concluso: uno precedente
     * rimasto senza scheda si recupera solo mentre il Banco tiene aperta la finestra delle rettifiche.
     *
     * @param oggi giorno corrente a Roma
     * @return questo trimestre, se è l'ultimo concluso
     * @throws DatiSchedaNonValidiException sul campo {@code trimestre} se non è concluso o è precedente all'ultimo
     */
    public Trimestre verificaCompilabile(LocalDate oggi) {
        verificaConcluso(oggi);
        if (!equals(ultimoConcluso(oggi))) {
            throw new DatiSchedaNonValidiException(NON_COMPILABILE, Map.of("trimestre", NON_COMPILABILE));
        }
        return this;
    }

    /**
     * @param oggi giorno corrente a Roma
     * @return se il trimestre è finito e quindi si può rendicontare
     */
    public boolean concluso(LocalDate oggi) {
        return compareTo(di(oggi)) < 0;
    }

    /** {@return i mesi del trimestre come li scrive il modello del committente, per esempio «LUGLIO - AGOSTO - SETTEMBRE 2026»} */
    public String mesiDelModello() {
        return MESI.get(numero - 1) + " " + anno;
    }

    @Override
    public int compareTo(Trimestre altro) {
        return anno != altro.anno ? Integer.compare(anno, altro.anno) : Integer.compare(numero, altro.numero);
    }
}
