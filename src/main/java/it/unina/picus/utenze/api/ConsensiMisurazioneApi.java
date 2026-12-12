package it.unina.picus.utenze.api;

import java.util.UUID;

/**
 * Dice a un modulo che spedisce email se un account ha acconsentito alla misurazione delle aperture con un'immagine
 * (#262). Il consenso si dà all'attivazione e si cambia dal profilo; la sua revoca arriva come
 * {@link ConsensoMisurazioneRevocato}.
 */
public interface ConsensiMisurazioneApi {

    /** Pagina delle preferenze sulla misurazione, linkata dalle email misurate: apre il profilo dopo l'accesso. */
    String PERCORSO_PREFERENZE = "/account/preferenze-email";

    /**
     * Controlla il consenso al momento dell'invio. Va chiamato nella transazione che prepara l'immagine: fino al suo
     * commit una revoca dello stesso account aspetta, così non lascia un'immagine valida preparata dopo la revoca.
     *
     * @param accountId account destinatario
     * @return {@code true} solo per un'OPT o un operatore attivo la cui ultima scelta è il consenso, dato sul testo
     *         dell'informativa in vigore
     */
    boolean misurazioneConsentita(UUID accountId);

    /**
     * Dice se Termini e informativa in vigore sono ancora versioni di prova: il Banco lo vede accanto all'interruttore,
     * perché la misurazione non va accesa per l'uso reale prima dei testi approvati.
     *
     * @return {@code true} se almeno uno dei due testi è una versione di prova
     */
    boolean testiDiProva();
}
