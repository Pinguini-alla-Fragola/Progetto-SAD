package it.unina.picus.utenze.interno.applicazione;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.IntStream;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;

/**
 * Tracciato CSV del Banco con le sue colonne obbligatorie, letto e scritto con le stesse regole per OPT e operatori:
 * UTF-8 con BOM, punto e virgola in scrittura, virgola o punto e virgola in lettura, virgolette controllate e celle
 * protette dalle formule dei fogli di calcolo. Così il file esportato è anche il modello da reimportare.
 */
final class TracciatoCsv {

    /** Righe di dati ammesse in un file: ognuna è una transazione, dentro una sola richiesta HTTP. */
    static final int MASSIMO_RIGHE = 1000;
    private static final char BOM = '﻿';
    private static final CSVFormat LETTURA = CSVFormat.RFC4180.builder()
            .setHeader()
            .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW)
            .get();
    private static final CSVFormat SCRITTURA = CSVFormat.RFC4180.builder().setDelimiter(';').get();

    private final List<String> colonne;
    private final RilevatoreSeparatoreCsv separatore;

    TracciatoCsv(List<String> colonne) {
        this.colonne = List.copyOf(colonne);
        this.separatore = new RilevatoreSeparatoreCsv(LETTURA, this.colonne);
    }

    /** {@return colonne obbligatorie, nell'ordine dell'intestazione scritta} */
    List<String> colonne() {
        return colonne;
    }

    /**
     * Scrive intestazione e righe, nell'ordine delle colonne, proteggendo ogni cella.
     *
     * @param righe valori di ogni riga, uno per colonna
     * @return file UTF-8 con BOM, perché i fogli di calcolo leggano bene le lettere accentate
     * @throws IOException se la scrittura in memoria non riesce
     */
    byte[] scrivi(Iterable<List<String>> righe) throws IOException {
        var file = new ByteArrayOutputStream();
        try (var csv = new CSVPrinter(new OutputStreamWriter(file, StandardCharsets.UTF_8), SCRITTURA)) {
            csv.getOut().append(BOM);
            csv.printRecord(colonne);
            for (List<String> riga : righe) {
                csv.printRecord(riga.stream().map(CellaCsvOpt::scrivi).toList());
            }
        }
        return file.toByteArray();
    }

    /**
     * Legge e chiude il file prima che il chiamante elabori le righe. Accetta il BOM UTF-8 facoltativo e numera le
     * righe fisiche a partire dall'intestazione.
     *
     * @param file contenuto UTF-8 del CSV con campi separati da virgola o punto e virgola
     * @param lettura conversione di un record nella riga del chiamante
     * @param <R> tipo della riga
     * @return righe nell'ordine originale, comprese quelle da scartare
     * @throws CsvOptNonValidoException se il file o le intestazioni non sono leggibili o le righe sono più di
     *         {@link #MASSIMO_RIGHE}
     */
    <R> List<R> leggi(InputStream file, LetturaRiga<R> lettura) {
        try (var lettore = new BufferedReader(new InputStreamReader(file, StandardCharsets.UTF_8.newDecoder()))) {
            saltaBom(lettore);
            char delimitatore = separatore.rileva(lettore);
            try (var parser = apri(lettore, delimitatore)) {
                verificaColonne(parser.getHeaderMap());
                return righe(parser, lettura);
            }
        } catch (IOException | UncheckedIOException ex) {
            throw new CsvOptNonValidoException(ex);
        }
    }

    /**
     * Valore di una colonna senza la protezione aggiunta in scrittura; vuoto se la riga è più corta.
     *
     * @param record riga letta
     * @param colonna nome della colonna
     * @return testo della cella
     */
    static String cella(CSVRecord record, String colonna) {
        return record.isSet(colonna) ? CellaCsvOpt.leggi(record.get(colonna)) : "";
    }

    /**
     * Errori della riga come riga di testo, uguali per ogni tracciato.
     *
     * @param record riga letta
     * @return errori sul numero di campi e sui caratteri, eventualmente nessuno
     */
    static List<String> erroriStrutturali(CSVRecord record) {
        List<String> errori = new ArrayList<>();
        if (!record.isConsistent()) {
            errori.add("Il numero di campi non corrisponde all'intestazione.");
        }
        if (record.stream().anyMatch(campo -> campo.indexOf(0) >= 0)) {
            errori.add("La riga contiene caratteri non validi.");
        }
        return errori;
    }

    /**
     * Segnala in ogni riga le chiavi ripetute nel file. Conta anche le righe già invalide, così ogni riga coinvolta
     * viene scartata; una chiave vuota non conta.
     *
     * @param righe righe del file
     * @param univoche chiavi che non devono ripetersi, nell'ordine dei messaggi
     * @param <R> tipo della riga
     * @return per ogni riga, nello stesso ordine, i messaggi delle sue chiavi ripetute
     */
    static <R> List<List<String>> ripetizioni(List<R> righe, List<Univoca<R>> univoche) {
        List<Map<String, Integer>> conteggi = univoche.stream().map(univoca -> {
            Map<String, Integer> perChiave = new HashMap<>();
            righe.forEach(riga -> perChiave.merge(univoca.chiave().apply(riga), 1, Integer::sum));
            return perChiave;
        }).toList();
        return righe.stream().map(riga -> IntStream.range(0, univoche.size())
                .filter(i -> ripetuta(univoche.get(i).chiave().apply(riga), conteggi.get(i)))
                .mapToObj(i -> univoche.get(i).messaggio()).toList()).toList();
    }

    private static boolean ripetuta(String chiave, Map<String, Integer> conteggi) {
        return !chiave.isEmpty() && conteggi.get(chiave) > 1;
    }

    private static void saltaBom(BufferedReader lettore) throws IOException {
        lettore.mark(1);
        if (lettore.read() != BOM) {
            lettore.reset();
        }
    }

    /** Commons CSV legge l'intestazione già qui: una colonna senza nome o ripetuta la rende inutilizzabile. */
    private static CSVParser apri(Reader lettore, char delimitatore) throws IOException {
        try {
            var formato = LETTURA.builder().setDelimiter(delimitatore).get();
            return formato.parse(new LettoreVirgoletteCsv(lettore, delimitatore));
        } catch (IllegalArgumentException ex) {
            throw new CsvOptNonValidoException("L'intestazione contiene colonne senza nome o duplicate.");
        }
    }

    private void verificaColonne(Map<String, Integer> intestazioni) {
        var mancanti = colonne.stream().filter(colonna -> !intestazioni.containsKey(colonna)).toList();
        if (!mancanti.isEmpty()) {
            throw new CsvOptNonValidoException("Colonne obbligatorie mancanti: " + String.join(", ", mancanti));
        }
    }

    private static <R> List<R> righe(CSVParser parser, LetturaRiga<R> lettura) {
        List<R> righe = new ArrayList<>();
        long numero = parser.getCurrentLineNumber() + 1;
        for (CSVRecord record : parser) {
            if (righe.size() == MASSIMO_RIGHE) {
                throw new CsvOptNonValidoException("Il file ha più di 1.000 righe: dividilo in più file.");
            }
            righe.add(lettura.leggi(numero, record));
            numero = parser.getCurrentLineNumber() + 1;
        }
        return righe;
    }

    /**
     * Chiave che non può comparire in due righe dello stesso file.
     *
     * @param messaggio errore da mostrare in ciascuna delle righe che la ripetono
     * @param chiave valore normalizzato della riga, vuoto se manca
     * @param <R> tipo della riga
     */
    record Univoca<R>(String messaggio, Function<R, String> chiave) {}

    /** Converte un record nella riga del tracciato, con il numero della sua prima linea fisica. */
    @FunctionalInterface
    interface LetturaRiga<R> {
        R leggi(long numero, CSVRecord record);
    }
}
