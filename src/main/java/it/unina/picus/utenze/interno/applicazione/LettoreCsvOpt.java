package it.unina.picus.utenze.interno.applicazione;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

import org.apache.commons.csv.CSVRecord;

import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;

/**
 * Legge il tracciato CSV delle OPT in tre passi: lettura del file con separatore e virgolette controllati, una
 * riga per record con i suoi errori strutturali, poi i duplicati interni al file.
 */
final class LettoreCsvOpt {

    private static final String CODICE = "codice_struttura";
    private static final String NOME = "nome_opt";
    private static final String COMUNE = "comune";
    private static final String EMAIL = "email";
    static final List<String> COLONNE_OBBLIGATORIE = List.of(CODICE, NOME, COMUNE, EMAIL);
    /** Tracciato del modello {@code /dati/modello-opt.csv}, lo stesso dell'esportazione. */
    static final TracciatoCsv TRACCIATO = new TracciatoCsv(COLONNE_OBBLIGATORIE);

    private static final List<TracciatoCsv.Univoca<Riga>> UNIVOCHE = List.of(
            new TracciatoCsv.Univoca<>("Codice struttura ripetuto nel file.", LettoreCsvOpt::chiaveCodice),
            new TracciatoCsv.Univoca<>("Email ripetuta nel file.", LettoreCsvOpt::chiaveEmail));

    private LettoreCsvOpt() {
    }

    /**
     * Legge e chiude il file prima che il chiamante possa applicare gli aggiornamenti.
     *
     * @param file contenuto UTF-8 del CSV con campi separati da virgola o punto e virgola
     * @return righe nell'ordine originale, comprese quelle da scartare
     * @throws CsvOptNonValidoException se il file o le intestazioni non sono leggibili
     */
    static List<Riga> leggi(InputStream file) {
        return segnalaDuplicati(TRACCIATO.leggi(file, LettoreCsvOpt::leggiRiga));
    }

    /** Crea una riga conservando codice ed email anche se mancano altre colonne. */
    private static Riga leggiRiga(long numero, CSVRecord record) {
        var dati = new ComandoRegistrazioneOpt(TracciatoCsv.cella(record, CODICE), TracciatoCsv.cella(record, NOME),
                TracciatoCsv.cella(record, COMUNE), TracciatoCsv.cella(record, EMAIL));
        return new Riga(numero, dati, TracciatoCsv.erroriStrutturali(record));
    }

    /** Ogni riga che ripete codice o email di un'altra viene scartata, insieme all'altra. */
    private static List<Riga> segnalaDuplicati(List<Riga> righe) {
        var ripetute = TracciatoCsv.ripetizioni(righe, UNIVOCHE);
        return IntStream.range(0, righe.size()).mapToObj(i -> {
            Riga riga = righe.get(i);
            List<String> errori = new ArrayList<>(riga.errori());
            errori.addAll(ripetute.get(i));
            return new Riga(riga.numero(), riga.dati(), errori);
        }).toList();
    }

    private static String chiaveCodice(Riga riga) {
        return riga.dati().codiceStruttura().strip().toUpperCase(Locale.ROOT);
    }

    private static String chiaveEmail(Riga riga) {
        return riga.dati().email().strip().toLowerCase(Locale.ROOT);
    }

    /** Riga del tracciato con numero fisico iniziale, valori ed eventuali errori del file. */
    record Riga(long numero, ComandoRegistrazioneOpt dati, List<String> errori) {
        Riga {
            errori = List.copyOf(errori);
        }
    }
}
