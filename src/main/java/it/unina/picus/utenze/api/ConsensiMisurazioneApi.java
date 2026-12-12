package it.unina.picus.utenze.api;

import java.util.UUID;

/**
 * Dice a un modulo che spedisce email se le email di un account possono portare l'immagine che conta le aperture
 * complessive (#262). La misurazione vale per tutte le OPT e gli operatori attivi, finché non si escludono dal
 * profilo; non distingue chi apre, perché l'immagine è uguale per tutti i destinatari di un invio.
 */
public interface ConsensiMisurazioneApi {

    /** Pagina delle preferenze sulla misurazione, linkata dalle email misurate: apre il profilo dopo l'accesso. */
    String PERCORSO_PREFERENZE = "/account/preferenze-email";

    /**
     * Controlla l'esclusione al momento dell'invio. Va chiamato nella transazione che prepara l'immagine: fino al suo
     * commit un'esclusione dello stesso account aspetta, così nessuna immagine nasce dopo l'esclusione.
     *
     * @param accountId account destinatario
     * @return {@code true} per un'OPT o un operatore attivo che non si è escluso: senza scelte la misurazione vale
     */
    boolean misurazioneConsentita(UUID accountId);

    /**
     * Dice se Termini e informativa in vigore sono ancora versioni di prova: il Banco lo vede accanto all'interruttore,
     * perché la misurazione non va usata per l'uso reale prima dei testi approvati.
     *
     * @return {@code true} se almeno uno dei due testi è una versione di prova
     */
    boolean testiDiProva();
}
