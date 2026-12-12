package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.UUID;

/**
 * Invito di un'OPT importata messo in coda nella transazione corrente: al commit
 * {@link ConsegnaInvitiImportazioneOpt} parte subito invece di aspettare il controllo periodico.
 *
 * @param accountId account dell'OPT da invitare
 */
record InvitoOptAccodato(UUID accountId) {

    InvitoOptAccodato {
        Objects.requireNonNull(accountId);
    }
}
