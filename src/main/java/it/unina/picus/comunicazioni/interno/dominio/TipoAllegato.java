package it.unina.picus.comunicazioni.interno.dominio;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * I tipi di file che si possono allegare: PDF, immagini PNG e JPEG, testo semplice. Sono quelli già indicati nel
 * modulo della pagina del Banco. Il tipo si riconosce dal contenuto del file, non dal nome né da quello che
 * dichiara il browser: un file rinominato non può fingersi un altro tipo. Che un PDF o un'immagine siano anche
 * completi e si possano aprire lo controlla {@link VerificaStrutturaAllegato}.
 */
public enum TipoAllegato {
    PDF("application/pdf", Set.of("pdf"), Firme.PDF),
    PNG("image/png", Set.of("png"), Firme.PNG),
    JPEG("image/jpeg", Set.of("jpg", "jpeg"), Firme.JPEG),
    /** Il testo non ha una firma: è l'ultima possibilità, se nessun formato binario corrisponde. */
    TESTO("text/plain", Set.of("txt"), Firme.NESSUNA);

    /** Caratteri decodificati alla volta per riconoscere un testo. */
    private static final int BLOCCO_DECODIFICA = 8192;

    private final String tipoMime;
    private final Set<String> estensioni;
    private final byte[] firma;

    TipoAllegato(String tipoMime, Set<String> estensioni, byte[] firma) {
        this.tipoMime = tipoMime;
        this.estensioni = estensioni;
        this.firma = firma;
    }

    public String tipoMime() {
        return tipoMime;
    }

    /**
     * Indica se il nome del file ha un'estensione coerente con questo tipo.
     *
     * @param nomeFile nome del file, con estensione
     * @return vero se l'estensione è una di quelle del tipo
     */
    public boolean ammette(String nomeFile) {
        int punto = nomeFile.lastIndexOf('.');
        return punto >= 0 && estensioni.contains(nomeFile.substring(punto + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * Ritrova il tipo a partire dal tipo MIME salvato.
     *
     * @param tipoMime tipo MIME
     * @return il tipo corrispondente, se è tra quelli ammessi
     */
    public static Optional<TipoAllegato> daTipoMime(String tipoMime) {
        return Arrays.stream(values()).filter(tipo -> tipo.tipoMime.equals(tipoMime)).findFirst();
    }

    /**
     * Riconosce il tipo guardando i primi byte del file, che per PDF, PNG e JPEG sono sempre gli stessi. Un file
     * senza una di queste firme è accettato solo se è testo semplice. Che un PDF o un'immagine sia anche integro
     * si controlla a parte con {@link VerificaStrutturaAllegato}.
     *
     * @param contenuto contenuto del file
     * @return il tipo riconosciuto, oppure vuoto se il file non è di un tipo ammesso
     */
    public static Optional<TipoAllegato> riconosci(byte[] contenuto) {
        return Arrays.stream(values())
                .filter(tipo -> tipo.firma.length > 0 && iniziaCon(contenuto, tipo.firma))
                .findFirst()
                .or(() -> testoSemplice(contenuto) ? Optional.of(TESTO) : Optional.empty());
    }

    /**
     * Testo semplice: UTF-8 valido, senza caratteri di controllo oltre a a capo e tabulazioni. Il file si decodifica a
     * blocchi in un solo buffer, senza costruire una stringa grande quanto il file. Il decodificatore UTF-8 rifiuta i
     * surrogati scritti come byte, quindi basta guardare i caratteri di controllo.
     */
    private static boolean testoSemplice(byte[] contenuto) {
        CharsetDecoder decodificatore = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer ingresso = ByteBuffer.wrap(contenuto);
        CharBuffer blocco = CharBuffer.allocate(BLOCCO_DECODIFICA);
        CoderResult esito;
        do {
            esito = decodificatore.decode(ingresso, blocco, true);
            if (esito.isError() || contieneControllo(blocco.flip())) {
                return false;
            }
            blocco.clear();
        } while (esito.isOverflow());
        esito = decodificatore.flush(blocco);
        return !esito.isError() && !contieneControllo(blocco.flip());
    }

    private static boolean contieneControllo(CharBuffer caratteri) {
        while (caratteri.hasRemaining()) {
            char carattere = caratteri.get();
            if (Character.isISOControl(carattere) && carattere != '\n' && carattere != '\r' && carattere != '\t') {
                return true;
            }
        }
        return false;
    }

    private static boolean iniziaCon(byte[] contenuto, byte[] firma) {
        return contenuto.length >= firma.length && Arrays.equals(contenuto, 0, firma.length, firma, 0, firma.length);
    }

    /** Primi byte che identificano i formati binari. */
    private static final class Firme {
        static final byte[] PDF = {'%', 'P', 'D', 'F', '-'};
        static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
        static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
        static final byte[] NESSUNA = {};

        private Firme() {
        }
    }
}
