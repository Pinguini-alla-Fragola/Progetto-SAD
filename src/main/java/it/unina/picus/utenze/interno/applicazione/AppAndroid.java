package it.unina.picus.utenze.interno.applicazione;

import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * App Android di PICUS (cartella {@code app/mobile}): nome del pacchetto e impronte SHA-256 dei certificati con cui
 * è firmata. Le impronte collegano l'app a questo sito in {@code /.well-known/assetlinks.json} e danno le origini
 * {@code android:apk-key-hash:...} con cui le passkey usate dall'app arrivano al server. Senza impronte nessuna app
 * è collegata: il file è una lista vuota e valgono solo le passkey del browser.
 */
@Component
public class AppAndroid {

    private static final Pattern FORMATO_PACCHETTO = Pattern.compile("[a-zA-Z]\\w*+(?:\\.[a-zA-Z]\\w*+)++");
    private static final Pattern FORMATO_IMPRONTA = Pattern.compile("\\p{XDigit}{2}(:\\p{XDigit}{2}){31}");
    private static final String PREFISSO_ORIGINE = "android:apk-key-hash:";

    private final String pacchetto;
    private final List<String> impronte;

    public AppAndroid(@Value("${picus.app-android.pacchetto:it.unina.picus.app}") String pacchetto,
            @Value("${picus.app-android.impronte:}") String impronte) {
        this.pacchetto = pacchetto.strip();
        if (!FORMATO_PACCHETTO.matcher(this.pacchetto).matches()) {
            throw new IllegalStateException("picus.app-android.pacchetto non è un nome di pacchetto Android valido.");
        }
        this.impronte = leggiImpronte(impronte);
    }

    private static List<String> leggiImpronte(String elenco) {
        Set<String> lette = new LinkedHashSet<>();
        for (String voce : elenco.split("[,\\s]+")) {
            if (voce.isEmpty()) {
                continue;
            }
            if (!FORMATO_IMPRONTA.matcher(voce).matches()) {
                throw new IllegalStateException("picus.app-android.impronte: ogni impronta è uno SHA-256 nel formato "
                        + "di keytool, 32 coppie esadecimali separate da due punti.");
            }
            lette.add(voce.toUpperCase(Locale.ROOT));
        }
        return List.copyOf(lette);
    }

    public String pacchetto() {
        return pacchetto;
    }

    /** Impronte SHA-256 in maiuscolo, nel formato di keytool e di assetlinks.json. */
    public List<String> impronte() {
        return impronte;
    }

    public boolean collegata() {
        return !impronte.isEmpty();
    }

    /** Origini WebAuthn dell'app: il prefisso Android seguito dall'impronta in Base64 URL senza padding. */
    public Set<String> originiPasskey() {
        Set<String> origini = new LinkedHashSet<>();
        for (String impronta : impronte) {
            byte[] byteImpronta = HexFormat.of().parseHex(impronta.replace(":", ""));
            origini.add(PREFISSO_ORIGINE + Base64.getUrlEncoder().withoutPadding().encodeToString(byteImpronta));
        }
        return Set.copyOf(origini);
    }
}
