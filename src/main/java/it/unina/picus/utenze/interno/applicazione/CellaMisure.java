package it.unina.picus.utenze.interno.applicazione;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

/**
 * La cella {@code misure} del CSV degli operatori: codici di catalogo separati da virgola. Un codice può contenere
 * a sua volta virgole e barre rovesciate: l'esportazione scrive {@code \,} per ogni virgola e raddoppia ogni barra,
 * così la cella si rilegge sempre con le stesse misure. In lettura una barra non seguita da virgola o barra resta com'è.
 */
final class CellaMisure {

    private static final char SEPARATORE = ',';
    private static final char ESCAPE = '\\';

    private CellaMisure() {
    }

    /**
     * Scrive i codici in ordine, separati da «, », con le virgole interne protette.
     *
     * @param codici codici di catalogo
     * @return contenuto della cella
     */
    static String scrivi(Collection<String> codici) {
        return String.join(", ", new TreeSet<>(codici).stream().map(CellaMisure::proteggi).toList());
    }

    /**
     * Legge la cella separando i codici sulle sole virgole non protette. Le uniche protezioni sono {@code \,} e
     * {@code \\}: una barra rovesciata davanti a qualunque altro carattere, o in fondo alla cella, resta com'è.
     *
     * @param cella contenuto della cella
     * @return pezzi della cella, da cui si ricavano i codici
     */
    static Lettura leggi(String cella) {
        List<String> pezzi = new ArrayList<>();
        var pezzo = new StringBuilder();
        for (int i = 0; i < cella.length(); i++) {
            char carattere = cella.charAt(i);
            if (carattere == ESCAPE && i + 1 < cella.length() && protetto(cella.charAt(i + 1))) {
                pezzo.append(cella.charAt(++i));
            } else if (carattere == SEPARATORE) {
                pezzi.add(pezzo.toString());
                pezzo.setLength(0);
            } else {
                pezzo.append(carattere);
            }
        }
        pezzi.add(pezzo.toString());
        return new Lettura(List.copyOf(pezzi));
    }

    private static boolean protetto(char carattere) {
        return carattere == SEPARATORE || carattere == ESCAPE;
    }

    private static String proteggi(String codice) {
        return codice.replace("\\", "\\\\").replace(",", "\\,");
    }

    /**
     * Cella divisa sulle virgole non protette.
     *
     * @param pezzi testo tra una virgola non protetta e l'altra, con gli spazi e senza i caratteri di protezione
     */
    record Lettura(List<String> pezzi) {

        /** Codici distinti, senza spazi esterni, nell'ordine del file. */
        List<String> codici() {
            return pezzi.stream().map(String::strip).filter(codice -> !codice.isEmpty()).distinct().toList();
        }

        Set<String> insieme() {
            return Set.copyOf(codici());
        }

        /**
         * Codici noti con una virgola scritti senza protezione, proprio come sono nel catalogo: la cella si legge in
         * due modi, per esempio {@code M01,M04} come una misura sola o come due. Riguarda i file compilati senza la
         * protezione; {@code M01, M04}, come la scrive l'esportazione, resta la coppia di misure.
         *
         * @param noti codici di catalogo che la riga potrebbe indicare
         * @return codici ambigui, eventualmente nessuno
         */
        List<String> ambigui(Collection<String> noti) {
            return noti.stream().filter(codice -> codice.indexOf(SEPARATORE) >= 0).filter(this::scrittoSenzaProtezione)
                    .sorted().toList();
        }

        /** Ogni virgola fra due pezzi è una virgola del codice: non serve unire più pezzi di quante ne contiene. */
        private boolean scrittoSenzaProtezione(String codice) {
            int virgole = (int) codice.chars().filter(carattere -> carattere == SEPARATORE).count();
            return IntStream.range(0, pezzi.size()).anyMatch(inizio -> IntStream
                    .range(inizio + 1, Math.min(inizio + virgole + 1, pezzi.size()))
                    .anyMatch(fine -> String.join(String.valueOf(SEPARATORE), pezzi.subList(inizio, fine + 1))
                            .strip().equals(codice)));
        }
    }
}
