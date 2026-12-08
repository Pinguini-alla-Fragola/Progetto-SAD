package it.unina.picus.monitoraggio.interno.esportazione;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Modello Excel (.xlsx) del committente da compilare. Il file è un archivio di parti XML: cambiano solo le celle del
 * foglio che il programma riempie, mentre stili, larghezze, unioni e impostazioni di stampa restano quelli del modello,
 * così il file scaricato ha lo stesso aspetto. Ogni cella da riempire esiste già nel modello, con il suo stile; i
 * testi sono stringhe in linea e mai formule, qualunque carattere contengano. Le formule del modello restano e ricevono
 * il risultato già calcolato, per i programmi che non le ricalcolano all'apertura.
 */
final class ModelloXlsx {

    private static final String PARTE_FOGLIO = "xl/worksheets/sheet1.xml";
    private static final Pattern CELLA = Pattern.compile(
            "<c r=\"([A-Z]{1,3}[0-9]{1,7})\"([^>]*?)(?:/>|>(.*?)</c>)", Pattern.DOTALL);
    private static final Pattern STILE = Pattern.compile(" s=\"([0-9]+)\"");
    private static final Pattern FORMULA = Pattern.compile("<f>[^<]*</f>");
    /** Data delle voci dell'archivio: fissa, così due file con gli stessi dati sono identici. */
    private static final LocalDateTime DATA_VOCI = LocalDateTime.of(2026, 1, 1, 0, 0);

    private final Map<String, byte[]> parti;
    private final String foglio;

    private ModelloXlsx(Map<String, byte[]> parti) {
        this.parti = parti;
        this.foglio = new String(Objects.requireNonNull(parti.get(PARTE_FOGLIO), "Foglio assente nel modello"),
                StandardCharsets.UTF_8);
    }

    /**
     * @param risorsa percorso del modello nel classpath
     * @return il modello letto
     * @throws IllegalStateException se il modello manca o non è leggibile
     */
    static ModelloXlsx carica(String risorsa) {
        try (InputStream file = ModelloXlsx.class.getResourceAsStream(risorsa)) {
            if (file == null) {
                throw new IllegalStateException("Modello Excel assente: " + risorsa);
            }
            Map<String, byte[]> parti = new LinkedHashMap<>();
            try (ZipInputStream archivio = new ZipInputStream(file)) {
                for (ZipEntry voce = archivio.getNextEntry(); voce != null; voce = archivio.getNextEntry()) {
                    parti.put(voce.getName(), archivio.readAllBytes());
                }
            }
            return new ModelloXlsx(parti);
        } catch (IOException ex) {
            throw new UncheckedIOException("Modello Excel illeggibile: " + risorsa, ex);
        }
    }

    /** {@return una compilazione vuota del modello} */
    Compilazione compila() {
        return new Compilazione();
    }

    /** Valori da scrivere nel modello, cella per cella. Una compilazione serve per un solo file. */
    final class Compilazione {

        private final Map<String, Valore> celle = new HashMap<>();

        /**
         * @param cella riferimento della cella, come B3
         * @param testo testo da scrivere; {@code null} o vuoto lascia la cella vuota
         * @return questa compilazione
         */
        Compilazione testo(String cella, String testo) {
            celle.put(cella, new Valore(testo == null || testo.isEmpty() ? null : testo, null, null));
            return this;
        }

        /**
         * @param cella riferimento della cella
         * @param numero numero da scrivere; {@code null} lascia la cella vuota
         * @return questa compilazione
         */
        Compilazione numero(String cella, Number numero) {
            return numero(cella, numero, null);
        }

        /**
         * @param cella riferimento della cella
         * @param numero numero da scrivere; {@code null} lascia la cella vuota
         * @param stile indice dello stile del modello da usare al posto di quello della cella; {@code null} per tenerlo
         * @return questa compilazione
         */
        Compilazione numero(String cella, Number numero, Integer stile) {
            celle.put(cella, new Valore(null, numero == null ? null : numerico(numero), stile));
            return this;
        }

        /**
         * @return il file compilato
         * @throws IllegalStateException se una cella indicata non è nel modello
         */
        byte[] file() {
            Map<String, Valore> daScrivere = new HashMap<>(celle);
            Matcher cella = CELLA.matcher(foglio);
            String compilato = cella.replaceAll(trovata -> {
                Valore valore = daScrivere.remove(trovata.group(1));
                return Matcher.quoteReplacement(valore == null ? trovata.group() : valore.xml(trovata));
            });
            if (!daScrivere.isEmpty()) {
                throw new IllegalStateException("Celle assenti nel modello: " + daScrivere.keySet());
            }
            return archivio(compilato.getBytes(StandardCharsets.UTF_8));
        }
    }

    private byte[] archivio(byte[] foglioCompilato) {
        ByteArrayOutputStream uscita = new ByteArrayOutputStream();
        try (ZipOutputStream archivio = new ZipOutputStream(uscita)) {
            for (Map.Entry<String, byte[]> parte : parti.entrySet()) {
                ZipEntry voce = new ZipEntry(parte.getKey());
                voce.setTimeLocal(DATA_VOCI);
                archivio.putNextEntry(voce);
                archivio.write(PARTE_FOGLIO.equals(parte.getKey()) ? foglioCompilato : parte.getValue());
                archivio.closeEntry();
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("File Excel non scritto", ex);
        }
        return uscita.toByteArray();
    }

    private static String numerico(Number numero) {
        return numero instanceof BigDecimal decimale ? decimale.stripTrailingZeros().toPlainString() : numero.toString();
    }

    /**
     * Nuovo contenuto di una cella: un testo, un numero o, se sono entrambi assenti, nulla.
     *
     * @param testo testo in linea
     * @param numero numero già in notazione XML
     * @param stile stile al posto di quello della cella del modello
     */
    private record Valore(String testo, String numero, Integer stile) {

        String xml(MatchResult trovata) {
            String apertura = "<c r=\"" + trovata.group(1) + "\"" + attributoStile(trovata.group(2));
            String formula = trovata.group(3) == null ? "" : primo(FORMULA, trovata.group(3));
            if (testo != null) {
                return apertura + " t=\"inlineStr\"><is><t xml:space=\"preserve\">" + XmlSicuro.testo(testo)
                        + "</t></is></c>";
            }
            if (numero != null) {
                return apertura + ">" + formula + "<v>" + numero + "</v></c>";
            }
            return formula.isEmpty() ? apertura + "/>" : apertura + ">" + formula + "</c>";
        }

        private String attributoStile(String attributiModello) {
            return stile == null ? primo(STILE, attributiModello) : " s=\"" + stile + "\"";
        }

        private static String primo(Pattern cercato, String testo) {
            Matcher trovato = cercato.matcher(testo);
            return trovato.find() ? trovato.group() : "";
        }
    }
}
