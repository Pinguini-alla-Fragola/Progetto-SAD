package it.unina.picus.comunicazioni.interno.dominio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;

import it.unina.picus.shared.OraDiRoma;

/**
 * Regole della misurazione delle aperture delle email (#262): codici delle immagini, finestra di conteggio, mesi e
 * soglia dei gruppi, tempi di conservazione.
 *
 * <p>Ogni email misurata porta un codice casuale, che non dice nulla dell'account né dell'indirizzo; il database ne
 * conserva solo l'impronta SHA-256. Un invio conta una volta, quando la spedizione riesce, e la prima richiesta
 * dell'immagine conta se arriva prima che passino {@link #FINESTRA} dall'invio. Mese e genere dell'invio formano il
 * gruppo del riepilogo: sotto {@link #SOGLIA_DESTINATARI} account distinti il Banco vede solo «Dati insufficienti».</p>
 */
public final class RegoleAperture {

    /** Durata della finestra in cui la prima richiesta dell'immagine conta, dall'invio riuscito: estremo escluso. */
    public static final Duration FINESTRA = Duration.ofHours(168);

    /** Account destinatari distinti che un gruppo deve raggiungere perché il Banco ne veda i conteggi. */
    public static final int SOGLIA_DESTINATARI = 10;

    /** Mesi per cui si conservano i conteggi di un gruppo, dalla chiusura del suo mese. */
    public static final int MESI_CONSERVAZIONE = 12;

    /** Byte casuali di un codice: 256 bit, scritti in 43 caratteri Base64 per URL. */
    private static final int BYTE_CODICE = 32;

    private static final Pattern FORMA_CODICE = Pattern.compile("[A-Za-z0-9_-]{43}");

    private static final SecureRandom CASO = new SecureRandom();

    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private RegoleAperture() {
    }

    /** {@return un nuovo codice casuale per l'immagine di un'email, da non scrivere mai nei log} */
    public static String nuovoCodice() {
        byte[] casuali = new byte[BYTE_CODICE];
        CASO.nextBytes(casuali);
        return BASE64_URL.encodeToString(casuali);
    }

    /**
     * Dice se un testo ha la forma di un codice: un indirizzo inventato o troncato si scarta senza cercarlo.
     *
     * @param codice testo arrivato con la richiesta dell'immagine
     * @return vero se può essere un codice di {@link #nuovoCodice()}
     */
    public static boolean formaValida(String codice) {
        return codice != null && FORMA_CODICE.matcher(codice).matches();
    }

    /**
     * Impronta con cui il database conserva un codice, al posto del codice.
     *
     * @param codice codice dell'immagine
     * @return SHA-256 del codice, in 64 cifre esadecimali
     */
    public static String impronta(String codice) {
        return sha256(codice);
    }

    /**
     * Chiave di un destinatario nel conteggio degli account distinti di un gruppo: un'impronta che vale solo per quel
     * mese e genere e non contiene istanti.
     *
     * @param gruppo mese e genere dell'invio
     * @param destinatarioId account destinatario
     * @return SHA-256 di mese, genere e account, in 64 cifre esadecimali
     */
    public static String chiaveDestinatario(GruppoAperture gruppo, UUID destinatarioId) {
        return sha256(gruppo.mese() + ":" + gruppo.genere().name() + ":" + destinatarioId);
    }

    /**
     * Mese di un invio, nell'ora di Roma.
     *
     * @param istante istante dell'invio riuscito
     * @return il primo giorno del mese
     */
    public static LocalDate meseDi(Instant istante) {
        return istante.atZone(OraDiRoma.FUSO).toLocalDate().withDayOfMonth(1);
    }

    /**
     * Istante in cui un mese comincia, nell'ora di Roma.
     *
     * @param mese primo giorno del mese
     * @return la mezzanotte di Roma del primo giorno
     */
    public static Instant inizio(LocalDate mese) {
        return mese.withDayOfMonth(1).atStartOfDay(OraDiRoma.FUSO).toInstant();
    }

    /**
     * Istante da cui i conteggi di un mese sono definitivi: la chiusura del mese più {@link #FINESTRA}, quando anche
     * l'ultimo invio del mese non può più registrare un caricamento.
     *
     * @param mese primo giorno del mese
     * @return l'istante da cui il riepilogo del mese si pubblica
     */
    public static Instant definitivoDal(LocalDate mese) {
        return inizio(mese.plusMonths(1)).plus(FINESTRA);
    }

    /**
     * Primo mese i cui conteggi si conservano ancora: quelli precedenti hanno passato {@link #MESI_CONSERVAZIONE}
     * mesi dalla chiusura.
     *
     * @param ora istante della verifica
     * @return il primo giorno del mese più vecchio da conservare
     */
    public static LocalDate primoMeseConservato(Instant ora) {
        return meseDi(ora).minusMonths(MESI_CONSERVAZIONE);
    }

    private static String sha256(String testo) {
        try {
            byte[] impronta = MessageDigest.getInstance("SHA-256").digest(testo.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(impronta);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 non disponibile", e);
        }
    }
}
