package it.unina.picus.utenze.interno.applicazione;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToLongFunction;

import org.slf4j.Logger;

import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;

/**
 * Elaborazione delle righe di un file del Banco, uguale per OPT e operatori: ogni riga ha la sua transazione e al
 * primo errore imprevisto l'importazione si ferma, con le righe precedenti registrate e un esito per ogni riga.
 */
final class CicloImportazione {

    static final String ERRORE_IMPREVISTO =
            "Errore imprevisto: la riga non è stata registrata e l'importazione si è interrotta. "
            + "Le righe precedenti sono registrate: riprova più tardi con le righe restanti.";

    private CicloImportazione() {
    }

    /**
     * Elabora le righe in ordine fino al primo errore imprevisto; le successive risultano non elaborate.
     *
     * @param righe righe del file
     * @param numero numero della riga nel file
     * @param passo elaborazione di una riga, nella sua transazione
     * @param log registro di chi importa
     * @param cosa importazione in corso, per il log: «Importazione OPT»
     * @param <R> tipo della riga
     * @return un esito per ogni riga, nello stesso ordine
     */
    static <R> List<RisultatoRiga> elabora(List<R> righe, ToLongFunction<R> numero, Function<R, RisultatoRiga> passo,
            Logger log, String cosa) {
        List<RisultatoRiga> esiti = new ArrayList<>(righe.size());
        Long rigaInErrore = null;
        for (R riga : righe) {
            long corrente = numero.applyAsLong(riga);
            if (rigaInErrore != null) {
                esiti.add(new RisultatoRiga(corrente, Esito.SCARTATA,
                        List.of("Riga non elaborata: l'importazione si è interrotta alla riga " + rigaInErrore + ".")));
                continue;
            }
            try {
                esiti.add(passo.apply(riga));
            } catch (RuntimeException ex) {
                // Solo il tipo di errore: il messaggio di un errore del database può contenere i valori della riga.
                log.error("{} interrotta alla riga {} (causa={})", cosa, corrente, ex.getClass().getSimpleName());
                rigaInErrore = corrente;
                esiti.add(new RisultatoRiga(corrente, Esito.SCARTATA, List.of(ERRORE_IMPREVISTO)));
            }
        }
        return esiti;
    }
}
