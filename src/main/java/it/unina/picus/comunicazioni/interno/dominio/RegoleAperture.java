package it.unina.picus.comunicazioni.interno.dominio;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.regex.Pattern;

import it.unina.picus.shared.OraDiRoma;

/**
 * Regole della misurazione delle aperture delle email (#262): codici delle immagini, finestra di conteggio, mesi,
 * soglia delle campagne e tempi di conservazione.
 *
 * <p>Ogni campagna, cioè il primo invio di una comunicazione o un suo sollecito, ha un solo codice casuale, uguale per
 * tutte le sue email: non dice nulla dei destinatari e conta soltanto le aperture complessive, anche ripetute, senza
 * sapere chi apre. I caricamenti contano dal primo passaggio di un'email della campagna al server di posta fino a
 * {@link #FINESTRA} dall'ultimo. Una campagna con meno di {@link #SOGLIA_EMAIL} email misurate non entra nei totali del
 * Banco, perché i suoi numeri potrebbero dire qualcosa di una persona.</p>
 */
public final class RegoleAperture {

    /** Finestra in cui i caricamenti contano, dall'ultimo passaggio al server di posta: estremo escluso. */
    public static final Duration FINESTRA = Duration.ofHours(168);

    /** Email misurate che una campagna deve raggiungere perché i suoi numeri entrino nei totali del Banco. */
    public static final int SOGLIA_EMAIL = 10;

    /** Mesi per cui si conservano i totali di una campagna, dalla chiusura del suo mese. */
    public static final int MESI_CONSERVAZIONE = 12;

    /** Byte casuali di un codice: 256 bit, scritti in 43 caratteri Base64 per URL. */
    private static final int BYTE_CODICE = 32;

    private static final Pattern FORMA_CODICE = Pattern.compile("[A-Za-z0-9_-]{43}");

    private static final SecureRandom CASO = new SecureRandom();

    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private RegoleAperture() {
    }

    /** {@return un nuovo codice casuale per l'immagine di una campagna, da non scrivere mai nei log} */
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
     * Mese di un invio, nell'ora di Roma.
     *
     * @param istante istante del passaggio al server di posta
     * @return il primo giorno del mese
     */
    public static LocalDate meseDi(Instant istante) {
        return istante.atZone(OraDiRoma.FUSO).toLocalDate().withDayOfMonth(1);
    }

    /**
     * Primo mese i cui totali si conservano ancora: quelli precedenti hanno passato {@link #MESI_CONSERVAZIONE} mesi
     * dalla chiusura.
     *
     * @param ora istante della verifica
     * @return il primo giorno del mese più vecchio da conservare
     */
    public static LocalDate primoMeseConservato(Instant ora) {
        return meseDi(ora).minusMonths(MESI_CONSERVAZIONE);
    }
}
