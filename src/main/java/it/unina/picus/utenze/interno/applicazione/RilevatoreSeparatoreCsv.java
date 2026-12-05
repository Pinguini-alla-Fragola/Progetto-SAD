package it.unina.picus.utenze.interno.applicazione;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;

import org.apache.commons.csv.CSVFormat;

/**
 * Sceglie il separatore del CSV, virgola o punto e virgola, contando le colonne attese che ciascuno fa riconoscere
 * nell'intestazione. Non basta cercare il carattere: un delimitatore può comparire nel nome di una colonna
 * facoltativa dell'altro formato.
 */
final class RilevatoreSeparatoreCsv {

    /** L'intestazione del tracciato è di poche centinaia di caratteri: oltre questo limite il file non è valido. */
    static final int MASSIMO_INTESTAZIONE = 64 * 1024;

    private final CSVFormat formato;
    private final List<String> colonneAttese;

    RilevatoreSeparatoreCsv(CSVFormat formato, List<String> colonneAttese) {
        this.formato = formato;
        this.colonneAttese = List.copyOf(colonneAttese);
    }

    /**
     * Legge la prima riga senza consumarla. A parità di colonne riconosciute sceglie la virgola.
     *
     * @param lettore file posizionato all'inizio dell'intestazione
     * @return il separatore da usare per tutto il file
     * @throws CsvOptNonValidoException se l'intestazione supera {@value #MASSIMO_INTESTAZIONE} caratteri
     */
    char rileva(BufferedReader lettore) throws IOException {
        lettore.mark(MASSIMO_INTESTAZIONE + 1);
        String intestazione = primaRiga(lettore);
        lettore.reset();
        return riconosciute(intestazione, ';') > riconosciute(intestazione, ',') ? ';' : ',';
    }

    /** La prima riga fino all'a capo fuori dalle virgolette: il nome di una colonna quotata può andare a capo. */
    private static String primaRiga(BufferedReader lettore) throws IOException {
        StringBuilder intestazione = new StringBuilder();
        boolean traVirgolette = false;
        int carattere;
        while (intestazione.length() <= MASSIMO_INTESTAZIONE && (carattere = lettore.read()) != -1) {
            if (carattere == '"') {
                traVirgolette = !traVirgolette;
            } else if (!traVirgolette && (carattere == '\r' || carattere == '\n')) {
                break;
            }
            intestazione.append((char) carattere);
        }
        if (intestazione.length() > MASSIMO_INTESTAZIONE) {
            throw new CsvOptNonValidoException("L'intestazione del file è troppo lunga.");
        }
        return intestazione.toString();
    }

    private long riconosciute(String intestazione, char separatore) {
        try (var parser = formato.builder().setDelimiter(separatore).get().parse(new StringReader(intestazione))) {
            var colonne = parser.getHeaderMap();
            return colonneAttese.stream().filter(colonne::containsKey).count();
        } catch (IOException | IllegalArgumentException ex) {
            return -1;
        }
    }
}
