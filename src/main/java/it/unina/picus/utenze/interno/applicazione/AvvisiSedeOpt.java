package it.unina.picus.utenze.interno.applicazione;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import it.unina.picus.utenze.interno.applicazione.ArchivioAnagraficaOpt.AnagraficaAttuale;

/**
 * Rimozioni segnalate al Banco per uno specifico CSV. In sessione rimangono solo impronte,
 * senza il file, gli indirizzi o le coordinate. La risposta HTTP contiene la sola anteprima.
 *
 * @param banco account che ha chiesto il controllo
 * @param file impronta del contenuto integrale del CSV
 * @param sedi impronte delle sedi da rimuovere per riga fisica del file
 */
public record AvvisiSedeOpt(UUID banco, String file, Map<Long, String> sedi) implements Serializable {

    private static final long serialVersionUID = 1L;

    public AvvisiSedeOpt {
        sedi = Map.copyOf(sedi);
    }

    /** Le avvertenze di un altro file o di un altro account non valgono per la conferma. */
    Map<Long, String> per(UUID autore, String improntaFile) {
        return banco.equals(autore) && file.equals(improntaFile) ? sedi : Map.of();
    }

    /** Identifica la sede da rimuovere e il passaggio tra i due comuni mostrato al Banco. */
    static String impronta(UUID account, AnagraficaAttuale attuale, String nuovoComune) {
        var sede = attuale.sede();
        // Il carattere NUL non può comparire nei campi di testo di PostgreSQL.
        String valori = String.join("\0", account.toString(), attuale.codiceStruttura(), attuale.comuneCodice(),
                nuovoComune, String.valueOf(sede.latitudine()), String.valueOf(sede.longitudine()), sede.indirizzo());
        return HexFormat.of().formatHex(sha256().digest(valori.getBytes(StandardCharsets.UTF_8)));
    }

    /** Ogni lettura ha un digest indipendente, anche per anteprime concorrenti. */
    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 non disponibile", ex);
        }
    }
}
