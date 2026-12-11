package it.unina.picus.richieste.interno.dominio;

import java.util.Map;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Regole sul motivo dell'annullamento di una richiesta (#28, criteri 10, 11, 12 e 15).
 *
 * <p>Chi può annullare lo decide {@link RegoleAccessoRichiesta#richiedi} con
 * {@link RichiesteApi.AzioneRichiesta#ANNULLA}, da chiamare per prima: a un account non
 * autorizzato non si rivela nulla sulle regole di stato. Se il motivo è obbligatorio lo decide lo
 * stato concreto ({@link StatoPratica#motivoAnnullamentoObbligatorio()}); qui restano la definizione di motivo vuoto e la validazione del testo da registrare.
 * Un motivo oscurato ({@link MotivoAnnullamento#oscurato}) passa solo dal controllo della forma: i dati personali
 * sono già segnaposto.
 */
public final class RegoleAnnullamento {

    /** Motivo registrato automaticamente quando il Banco revoca l'utenza dell'erogatore assegnato (#67). */
    public static final String MOTIVO_REVOCA_EROGATORE = "Revoca dell'utenza dell'erogatore assegnato";

    private static final int LUNGHEZZA_MASSIMA_MOTIVO = 500;

    private RegoleAnnullamento() {
    }

    /**
     * Prepara il motivo del primo annullamento per la persistenza, così come l'ha scritto chi annulla.
     *
     * @param motivo testo già valutato rispetto allo stato di partenza
     * @return testo originale o {@code null} se il motivo è vuoto
     * @throws DatiRichiestaNonValidiException se il motivo non supera {@link #controllaForma}, oppure contiene email,
     *         telefoni, codici fiscali o IBAN: il motivo lo leggono Banco e titolare e non deve portare i dati delle
     *         persone assistite
     */
    static String motivoDaRegistrare(String motivo) {
        controllaForma(motivo);
        if (eVuoto(motivo)) {
            return null;
        }
        if (FormatiIdentificativi.contieneIdentificativi(motivo)) {
            throw new DatiRichiestaNonValidiException(Map.of("motivo", "Togli email, telefoni, codici fiscali e IBAN:"
                    + " il motivo non riguarda le persone assistite"));
        }
        return motivo;
    }

    /**
     * Controlla la forma del motivo scritto da chi annulla, prima di registrarlo o di oscurarlo.
     *
     * @param motivo testo scritto, anche vuoto
     * @throws DatiRichiestaNonValidiException se il motivo supera il limite, oppure contiene Unicode malformato o
     *         caratteri di controllo diversi da tabulazioni e ritorni a capo
     */
    static void controllaForma(String motivo) {
        if (motivo != null && motivo.length() > LUNGHEZZA_MASSIMA_MOTIVO) {
            throw new DatiRichiestaNonValidiException(Map.of("motivo",
                    "Il motivo può contenere al massimo " + LUNGHEZZA_MASSIMA_MOTIVO + " caratteri"));
        }
        if (!eVuoto(motivo) && (Testo.contieneCaratteriDiControllo(motivo, Impaginazione.AMMESSA)
                || motivo.codePoints().anyMatch(c -> c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE))) {
            throw new DatiRichiestaNonValidiException(Map.of("motivo", "Usa testo semplice per il motivo"));
        }
    }

    /**
     * Dice se il motivo manca: {@code null} oppure fatto solo di spazi, anche non separabili come
     * U+00A0 e U+202F, che {@code isBlank()} non considera spazi.
     */
    static boolean eVuoto(String motivo) {
        return motivo == null
                || motivo.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
    }
}
