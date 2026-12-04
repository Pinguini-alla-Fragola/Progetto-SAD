package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.DatiMonitoraggioNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

/**
 * L'unica regola del periodo di rendicontazione, uguale per schede, conteggi e configurazione delle categorie:
 * anno tra {@value #ANNO_MINIMO} e {@value #ANNO_MASSIMO} e trimestre tra 1 e 4. Ogni anno e trimestre che arriva
 * dall'esterno diventa un {@link Trimestre} solo passando da qui.
 */
public final class PeriodoRendicontazione {

    public static final int ANNO_MINIMO = 2000;
    public static final int ANNO_MASSIMO = 2100;
    /** Ordine cronologico dei trimestri. */
    public static final Comparator<Trimestre> ORDINE =
            Comparator.comparingInt(Trimestre::anno).thenComparingInt(Trimestre::numero);

    private static final String MESSAGGIO = "Periodo di riferimento non valido.";

    private PeriodoRendicontazione() {
    }

    /**
     * Legge il periodo indicato con i campi {@code anno} e {@code trimestre}.
     *
     * @param anno anno indicato, anche assente
     * @param numero trimestre indicato, anche assente
     * @return il trimestre corrispondente
     * @throws DatiConteggiNonValidiException se l'anno o il trimestre mancano o sono fuori intervallo
     */
    public static Trimestre leggi(Integer anno, Integer numero) {
        return leggi(anno, numero, "anno", "trimestre");
    }

    /**
     * Legge il periodo indicato, segnalando gli errori con i nomi dei campi di provenienza.
     *
     * @param anno anno indicato, anche assente
     * @param numero trimestre indicato, anche assente
     * @param campoAnno nome del campo dell'anno
     * @param campoTrimestre nome del campo del trimestre
     * @return il trimestre corrispondente
     * @throws DatiConteggiNonValidiException se l'anno o il trimestre mancano o sono fuori intervallo
     */
    public static Trimestre leggi(Integer anno, Integer numero, String campoAnno, String campoTrimestre) {
        Map<String, String> errori = errori(anno, numero, campoAnno, campoTrimestre);
        if (!errori.isEmpty()) {
            throw new DatiConteggiNonValidiException(MESSAGGIO, errori);
        }
        return new Trimestre(anno, numero);
    }

    /**
     * Verifica un trimestre ricevuto da un altro strato con la stessa regola di {@link #leggi(Integer, Integer)}.
     *
     * @param periodo trimestre da verificare
     * @param campoAnno nome del campo dell'anno
     * @param campoTrimestre nome del campo del trimestre
     * @throws DatiConteggiNonValidiException se il trimestre è fuori intervallo
     */
    public static void verifica(Trimestre periodo, String campoAnno, String campoTrimestre) {
        leggi(periodo.anno(), periodo.numero(), campoAnno, campoTrimestre);
    }

    /**
     * Verifica un intervallo inclusivo di trimestri: entrambi gli estremi validi e il primo non successivo al
     * secondo.
     *
     * @param da trimestre iniziale
     * @param a trimestre finale
     * @throws IllegalArgumentException se manca un estremo o l'ordine è invertito
     * @throws DatiConteggiNonValidiException se un estremo è fuori intervallo
     */
    public static void verificaIntervallo(Trimestre da, Trimestre a) {
        if (da == null || a == null) {
            throw new DatiMonitoraggioNonValidiException("Periodo iniziale e finale obbligatori.");
        }
        verifica(da, "anno", "trimestre");
        verifica(a, "annoFine", "trimestreFine");
        if (ORDINE.compare(da, a) > 0) {
            throw new DatiMonitoraggioNonValidiException("Il trimestre iniziale non può essere successivo a quello finale.");
        }
    }

    private static Map<String, String> errori(Integer anno, Integer numero, String campoAnno, String campoTrimestre) {
        Map<String, String> errori = new LinkedHashMap<>();
        if (anno == null || anno < ANNO_MINIMO || anno > ANNO_MASSIMO) {
            errori.put(campoAnno, "L'anno deve essere compreso tra " + ANNO_MINIMO + " e " + ANNO_MASSIMO + ".");
        }
        if (numero == null || numero < 1 || numero > 4) {
            errori.put(campoTrimestre, "Il trimestre deve essere compreso tra 1 e 4.");
        }
        return errori;
    }
}
