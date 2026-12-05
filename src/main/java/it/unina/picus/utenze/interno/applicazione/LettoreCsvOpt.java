package it.unina.picus.utenze.interno.applicazione;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;

import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;

/**
 * Legge il tracciato CSV delle OPT in tre passi: lettura del file con separatore e virgolette controllati, una
 * riga per record con i suoi errori strutturali, poi i duplicati interni al file.
 */
final class LettoreCsvOpt {

    private static final String CODICE = "codice_struttura";
    private static final String NOME = "nome_opt";
    private static final String COMUNE = "comune";
    private static final String CODICE_FISCALE = "codice_fiscale";
    private static final String EMAIL = "email";
    private static final List<String> COLONNE_OBBLIGATORIE = List.of(CODICE, NOME, COMUNE, CODICE_FISCALE, EMAIL);
    private static final CSVFormat FORMATO = CSVFormat.RFC4180.builder()
            .setHeader()
            .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW)
            .get();
    private static final RilevatoreSeparatoreCsv SEPARATORE =
            new RilevatoreSeparatoreCsv(FORMATO, COLONNE_OBBLIGATORIE);

    private LettoreCsvOpt() {
    }

    /**
     * Legge e chiude il file prima che il chiamante possa applicare gli aggiornamenti.
     * Accetta il BOM UTF-8 facoltativo e numera le righe fisiche a partire dall'intestazione.
     *
     * @param file contenuto UTF-8 del CSV con campi separati da virgola o punto e virgola
     * @return righe nell'ordine originale, comprese quelle da scartare
     * @throws CsvOptNonValidoException se il file o le intestazioni non sono leggibili
     */
    static List<Riga> leggi(InputStream file) {
        try (var lettore = new BufferedReader(new InputStreamReader(file, StandardCharsets.UTF_8.newDecoder()))) {
            saltaBom(lettore);
            char separatore = SEPARATORE.rileva(lettore);
            try (var parser = apri(lettore, separatore)) {
                verificaColonne(parser.getHeaderMap());
                return segnalaDuplicati(righe(parser));
            }
        } catch (IOException | UncheckedIOException ex) {
            throw new CsvOptNonValidoException(ex);
        }
    }

    private static void saltaBom(BufferedReader lettore) throws IOException {
        lettore.mark(1);
        if (lettore.read() != '\uFEFF') {
            lettore.reset();
        }
    }

    /** Commons CSV legge l'intestazione già qui: una colonna senza nome o ripetuta la rende inutilizzabile. */
    private static CSVParser apri(Reader lettore, char separatore) throws IOException {
        try {
            var formato = FORMATO.builder().setDelimiter(separatore).get();
            return formato.parse(new LettoreVirgoletteCsv(lettore, separatore));
        } catch (IllegalArgumentException ex) {
            throw new CsvOptNonValidoException("L'intestazione contiene colonne senza nome o duplicate.");
        }
    }

    private static void verificaColonne(Map<String, Integer> intestazioni) {
        var mancanti = COLONNE_OBBLIGATORIE.stream()
                .filter(colonna -> !intestazioni.containsKey(colonna))
                .toList();
        if (!mancanti.isEmpty()) {
            throw new CsvOptNonValidoException("Colonne obbligatorie mancanti: " + String.join(", ", mancanti));
        }
    }

    private static List<Riga> righe(CSVParser parser) {
        List<Riga> righe = new ArrayList<>();
        long numero = parser.getCurrentLineNumber() + 1;
        for (CSVRecord record : parser) {
            righe.add(leggiRiga(numero, record));
            numero = parser.getCurrentLineNumber() + 1;
        }
        return righe;
    }

    /** Crea una riga conservando codice ed email anche se mancano altre colonne. */
    private static Riga leggiRiga(long numero, CSVRecord record) {
        var dati = new ComandoRegistrazioneOpt(valore(record, CODICE), valore(record, NOME),
                valore(record, COMUNE), valore(record, CODICE_FISCALE), valore(record, EMAIL));
        List<String> errori = new ArrayList<>();
        if (!record.isConsistent()) {
            errori.add("Il numero di campi non corrisponde all'intestazione.");
        }
        if (record.stream().anyMatch(campo -> campo.indexOf(0) >= 0)) {
            errori.add("La riga contiene caratteri non validi.");
        }
        return new Riga(numero, dati, errori);
    }

    private static String valore(CSVRecord record, String colonna) {
        return record.isSet(colonna) ? record.get(colonna) : "";
    }

    /** Conta anche le occorrenze nelle righe già invalide, così ogni riga coinvolta viene scartata. */
    private static List<Riga> segnalaDuplicati(List<Riga> righe) {
        Map<String, Integer> codici = new HashMap<>();
        Map<String, Integer> email = new HashMap<>();
        for (Riga riga : righe) {
            codici.merge(chiaveCodice(riga), 1, Integer::sum);
            email.merge(chiaveEmail(riga), 1, Integer::sum);
        }

        return righe.stream().map(riga -> {
            List<String> errori = new ArrayList<>(riga.errori());
            if (ripetuto(chiaveCodice(riga), codici)) {
                errori.add("Codice struttura ripetuto nel file.");
            }
            if (ripetuto(chiaveEmail(riga), email)) {
                errori.add("Email ripetuta nel file.");
            }
            return new Riga(riga.numero(), riga.dati(), errori);
        }).toList();
    }

    private static boolean ripetuto(String chiave, Map<String, Integer> conteggi) {
        return !chiave.isEmpty() && conteggi.getOrDefault(chiave, 0) > 1;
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
