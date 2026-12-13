package it.unina.picus.rendicontazione.compilatori;

import java.util.Objects;
import java.util.UUID;

/**
 * Stato completo di un account OPT od OPERATORE dopo un cambiamento, come lo pubblica Utenze.
 *
 * @param accountId account
 * @param ruolo ruolo dell'account
 * @param stato stato dell'account
 * @param nome nome visualizzato
 * @param riferimento codice struttura per una OPT, tipologia per un operatore; {@code null} se manca
 * @param sequenza sequenza dell'evento in Utenze: cresce a ogni cambiamento
 */
record FotografiaAccount(UUID accountId, RuoloCompilatore ruolo, StatoAccount stato, String nome, String riferimento,
        long sequenza) {

    FotografiaAccount {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(ruolo, "ruolo");
        Objects.requireNonNull(stato, "stato");
        Objects.requireNonNull(nome, "nome");
    }

    /** Ruoli degli account che compilano le schede. */
    enum RuoloCompilatore {
        /** Organizzazione partner territoriale. */
        OPT,
        /** Operatore del Banco. */
        OPERATORE
    }

    /** Stati di un account in Utenze. */
    enum StatoAccount {
        /** Creato e da attivare. */
        IN_ATTESA_DI_ATTIVAZIONE,
        /** Abilitato all'accesso. */
        ATTIVO,
        /** Accesso revocato. */
        REVOCATO
    }
}
