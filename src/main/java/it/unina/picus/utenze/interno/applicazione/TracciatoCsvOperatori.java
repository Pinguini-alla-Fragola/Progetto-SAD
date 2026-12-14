package it.unina.picus.utenze.interno.applicazione;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.IntStream;

import org.apache.commons.csv.CSVRecord;

import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import it.unina.picus.utenze.interno.applicazione.ArchivioAnagraficaOperatori.AnagraficaOperatore;
import it.unina.picus.utenze.interno.applicazione.TracciatoCsv.Univoca;
import it.unina.picus.utenze.interno.dominio.CampoOperatore;

/**
 * Il CSV degli operatori, uguale in esportazione e nel modello {@code /dati/modello-operatori.csv}: i campi del modulo
 * «Nuovo operatore», con il comune come codice ISTAT, le misure come codici di catalogo separati da virgola, la
 * tipologia come {@code interno} o {@code esterno} e {@code a_distanza} come {@code sì} o {@code no}.
 */
final class TracciatoCsvOperatori {

    private static final String NOME = "nome";
    private static final String COGNOME = "cognome";
    private static final String CODICE_FISCALE = "codice_fiscale";
    private static final String EMAIL = "email";
    private static final String TELEFONO = "telefono";
    private static final String TIPOLOGIA = "tipologia";
    private static final String COMUNE = "comune";
    private static final String MISURE = "misure";
    private static final String A_DISTANZA = "a_distanza";
    static final TracciatoCsv TRACCIATO = new TracciatoCsv(
            List.of(NOME, COGNOME, CODICE_FISCALE, EMAIL, TELEFONO, TIPOLOGIA, COMUNE, MISURE, A_DISTANZA));

    private static final Map<TipoErogatore, String> TIPOLOGIE = Map.of(
            TipoErogatore.INTERNO_BANCO, "interno", TipoErogatore.ESTERNO_PAGATO_BANCO, "esterno");
    private static final Map<String, String> COLONNE_DEI_CAMPI = Map.of(CampoOperatore.CODICE_FISCALE, CODICE_FISCALE,
            CampoOperatore.TIPOLOGIA, TIPOLOGIA, CampoOperatore.CENTRO_PICUS, A_DISTANZA);
    private static final String SI = "sì";
    private static final String NO = "no";
    private static final List<Univoca<Riga>> UNIVOCHE = List.of(
            new Univoca<>("Codice fiscale ripetuto nel file.",
                    riga -> riga.campi().codiceFiscale().replaceAll("\\s+", "").toUpperCase(Locale.ROOT)),
            new Univoca<>("Email ripetuta nel file.", riga -> riga.campi().email().strip().toLowerCase(Locale.ROOT)));

    private TracciatoCsvOperatori() {
    }

    /**
     * Valori della riga esportata, nell'ordine delle colonne.
     *
     * @param operatore anagrafica registrata
     * @param istat codice ISTAT del comune
     * @param codiciMisure codici di catalogo delle misure, per identificativo
     * @return celle della riga; quelle senza valore sono vuote
     */
    static List<String> riga(AnagraficaOperatore operatore, String istat, Map<Long, String> codiciMisure) {
        String misure = String.join(", ", operatore.misure().stream().map(codiciMisure::get)
                .filter(Objects::nonNull).sorted().toList());
        return List.of(testo(operatore.nome()), testo(operatore.cognome()), testo(operatore.codiceFiscale()),
                testo(operatore.email()), testo(operatore.telefono()), TIPOLOGIE.getOrDefault(operatore.tipologia(), ""),
                istat, misure, operatore.centroPicus() ? SI : NO);
    }

    /**
     * Legge e chiude il file, segnalando in ogni riga i codici fiscali e le email ripetuti.
     *
     * @param file contenuto UTF-8 del CSV
     * @return righe nell'ordine originale, comprese quelle da scartare
     * @throws CsvOptNonValidoException se il file o le intestazioni non sono leggibili
     */
    static List<Riga> leggi(InputStream file) {
        List<Riga> righe = TRACCIATO.leggi(file, TracciatoCsvOperatori::leggiRiga);
        var ripetute = TracciatoCsv.ripetizioni(righe, UNIVOCHE);
        return IntStream.range(0, righe.size()).mapToObj(i -> righe.get(i).conErrori(ripetute.get(i))).toList();
    }

    /**
     * Traduce le celle nei valori del modulo «Nuovo operatore»: tipologia, comune e misure nei codici di PICUS.
     * Un comune sconosciuto resta com'è, perché lo segnalino le regole dell'operatore.
     *
     * @param campi celle della riga
     * @param comune codice canonico del comune a partire dal codice ISTAT
     * @param misure identificativo delle misure attive per codice
     * @return comando da validare, con gli errori dei valori che non si possono tradurre
     */
    static Conversione converti(Campi campi, Function<String, Optional<String>> comune, Map<String, Long> misure) {
        List<String> errori = new ArrayList<>();
        String tipologia = TIPOLOGIE.entrySet().stream()
                .filter(voce -> voce.getValue().equalsIgnoreCase(campi.tipologia().strip()))
                .map(voce -> voce.getKey().name()).findFirst().orElse(null);
        if (tipologia == null) {
            errori.add("Tipologia non valida: scrivi interno o esterno.");
        }
        Optional<Boolean> aDistanza = sceltaSiNo(campi.aDistanza());
        if (aDistanza.isEmpty()) {
            errori.add("Valore di a_distanza non valido: scrivi sì o no.");
        }
        List<String> codici = codiciMisure(campi.misure());
        List<String> sconosciute = codici.stream().filter(codice -> !misure.containsKey(codice)).toList();
        if (!sconosciute.isEmpty()) {
            errori.add("Misure non trovate o non attive: " + String.join(", ", sconosciute) + ".");
        }
        String istat = campi.comune().strip();
        var comando = new ComandoCreaOperatore(campi.nome(), campi.cognome(), campi.codiceFiscale(), campi.email(),
                campi.telefono(), comune.apply(istat).orElse(istat), tipologia,
                codici.stream().map(misure::get).filter(Objects::nonNull).toList(), aDistanza.orElse(false));
        return new Conversione(comando, errori);
    }

    /**
     * Messaggio di una regola dell'operatore con il nome della colonna del file a cui si riferisce.
     *
     * @param campo campo del modulo, come in {@link CampoOperatore}
     * @param messaggio testo della regola
     * @return per esempio «codice_fiscale: Usa solo lettere e numeri.»
     */
    static String messaggio(String campo, String messaggio) {
        String testo = messaggio.endsWith(".") ? messaggio : messaggio + ".";
        return COLONNE_DEI_CAMPI.getOrDefault(campo, campo) + ": " + testo;
    }

    private static List<String> codiciMisure(String cella) {
        return Arrays.stream(cella.split(",")).map(String::strip).filter(codice -> !codice.isEmpty()).distinct()
                .toList();
    }

    /** Accetta anche «si» senza accento e le maiuscole; una cella vuota vale no. */
    private static Optional<Boolean> sceltaSiNo(String cella) {
        String valore = cella.strip().toLowerCase(Locale.ITALIAN);
        if (valore.isEmpty() || NO.equals(valore)) {
            return Optional.of(false);
        }
        return SI.equals(valore) || "si".equals(valore) ? Optional.of(true) : Optional.empty();
    }

    private static Riga leggiRiga(long numero, CSVRecord record) {
        var campi = new Campi(TracciatoCsv.cella(record, NOME), TracciatoCsv.cella(record, COGNOME),
                TracciatoCsv.cella(record, CODICE_FISCALE), TracciatoCsv.cella(record, EMAIL),
                TracciatoCsv.cella(record, TELEFONO), TracciatoCsv.cella(record, TIPOLOGIA),
                TracciatoCsv.cella(record, COMUNE), TracciatoCsv.cella(record, MISURE),
                TracciatoCsv.cella(record, A_DISTANZA));
        return new Riga(numero, campi, TracciatoCsv.erroriStrutturali(record));
    }

    private static String testo(String valore) {
        return valore == null ? "" : valore;
    }

    /** Celle di una riga così come sono nel file, senza la protezione dalle formule. */
    record Campi(String nome, String cognome, String codiceFiscale, String email, String telefono, String tipologia,
            String comune, String misure, String aDistanza) {}

    /**
     * Riga del file con il numero della sua prima linea fisica e gli errori trovati nel file.
     *
     * @param numero prima linea fisica, contando l'intestazione come 1
     * @param campi celle della riga
     * @param errori errori strutturali e ripetizioni
     */
    record Riga(long numero, Campi campi, List<String> errori) {
        Riga {
            errori = List.copyOf(errori);
        }

        Riga conErrori(Collection<String> altri) {
            var tutti = new ArrayList<>(errori);
            tutti.addAll(altri);
            return new Riga(numero, campi, tutti);
        }
    }

    /**
     * Comando del modulo «Nuovo operatore» ricavato dalla riga.
     *
     * @param comando campi da validare con le regole dell'operatore
     * @param errori valori della riga che non si possono tradurre
     */
    record Conversione(ComandoCreaOperatore comando, List<String> errori) {
        Conversione {
            errori = List.copyOf(errori);
        }
    }
}
