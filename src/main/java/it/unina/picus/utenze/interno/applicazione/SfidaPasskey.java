package it.unina.picus.utenze.interno.applicazione;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Sfida WebAuthn in corso. Il controller la tiene nella sessione HTTP tra l'avvio e la conclusione: non la
 * rimanda mai al browser, a cui va solo {@link #opzioni()}.
 *
 * @param opzioni opzioni da passare al browser, in JSON
 * @param stato stato della sfida da riconsegnare al servizio alla conclusione
 * @param accountId account della registrazione; vuoto per un accesso
 * @param etichetta nome scelto per la passkey in registrazione; vuoto per un accesso
 * @param scadenza istante dopo il quale la sfida non vale più
 * @param versioneCredenziali versione delle credenziali dell'account quando la registrazione è stata autorizzata
 *        con la password; vuota per un accesso
 */
public record SfidaPasskey(String opzioni, String stato, UUID accountId, String etichetta, Instant scadenza,
        Long versioneCredenziali) implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Sfida che non dipende dalla versione delle credenziali, come quella di un accesso. */
    public SfidaPasskey(String opzioni, String stato, UUID accountId, String etichetta, Instant scadenza) {
        this(opzioni, stato, accountId, etichetta, scadenza, null);
    }

    @Override
    public String toString() {
        return "SfidaPasskey[...]";
    }
}
