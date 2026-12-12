package it.unina.picus.shared.interno;

import java.util.UUID;

/** Emette i token con cui PICUS chiama i servizi interni a nome di un utente autenticato. */
public interface TokenInterni {

    /** Durata di ogni token, in secondi. */
    long DURATA_SECONDI = 60;

    /**
     * Token per una chiamata alla Rendicontazione: JWT EdDSA con {@code iss=picus}, {@code aud=rendicontazione},
     * {@code sub} l'account, il claim {@code ruolo}, {@code jti}, {@code iat} ed {@code exp} dopo
     * {@value #DURATA_SECONDI} secondi, e il {@code kid} della chiave nell'intestazione.
     *
     * @param accountId account dell'utente per cui si chiama
     * @param ruolo ruolo dell'utente: {@code BANCO}, {@code OPT} o {@code OPERATORE}
     * @return il token compatto, da mandare come {@code Authorization: Bearer}
     */
    String perRendicontazione(UUID accountId, String ruolo);
}
