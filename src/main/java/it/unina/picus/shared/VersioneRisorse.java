package it.unina.picus.shared;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

/**
 * Versione dei moduli JS e dei fogli di stile: le prime cifre dell'impronta SHA-256 del loro contenuto, calcolata
 * all'avvio. Cambia solo quando cambia un file, così una nuova versione dell'applicazione con le stesse risorse non
 * costringe i browser a riscaricarle. La versione del progetto non serve allo scopo, perché resta la stessa tra un
 * rilascio e l'altro.
 */
final class VersioneRisorse {

    /** Cartelle delle risorse versionate, nel classpath. */
    static final String[] CARTELLE = {"static/js", "static/css"};

    private static final int CIFRE = 10;

    private VersioneRisorse() {
    }

    /** {@return la versione delle risorse nel classpath} */
    static String calcola() {
        return calcola(new PathMatchingResourcePatternResolver());
    }

    static String calcola(ResourcePatternResolver risorse) {
        MessageDigest impronta = sha256();
        try {
            for (String cartella : CARTELLE) {
                Resource[] file = risorse.getResources("classpath:/" + cartella + "/**/*.*");
                Arrays.sort(file, Comparator.comparing(VersioneRisorse::percorso));
                for (Resource risorsa : file) {
                    aggiungi(impronta, cartella, risorsa);
                }
            }
        } catch (IOException errore) {
            throw new UncheckedIOException("Risorse statiche non leggibili", errore);
        }
        return HexFormat.of().formatHex(impronta.digest()).substring(0, CIFRE);
    }

    private static void aggiungi(MessageDigest impronta, String cartella, Resource risorsa) throws IOException {
        if (!risorsa.isReadable()) {
            return;
        }
        String percorso = percorso(risorsa);
        // Il percorso relativo entra nell'impronta: un file spostato o rinominato cambia la versione.
        impronta.update(percorso.substring(percorso.lastIndexOf(cartella)).getBytes(StandardCharsets.UTF_8));
        try (InputStream contenuto = risorsa.getInputStream()) {
            impronta.update(contenuto.readAllBytes());
        }
    }

    private static String percorso(Resource risorsa) {
        try {
            return risorsa.getURL().getPath();
        } catch (IOException errore) {
            throw new UncheckedIOException(errore);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException errore) {
            throw new IllegalStateException("SHA-256 non disponibile", errore);
        }
    }
}
