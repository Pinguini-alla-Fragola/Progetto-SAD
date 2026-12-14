package it.unina.picus.utenze.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Identità degli account per gli assistenti AI collegati con MCP (ADR-022). Il consenso si dà da una sessione del
 * browser; ogni chiamata dell'assistente ricontrolla poi l'account come una sessione: revocato o con la password
 * cambiata dopo il consenso, l'assistente non passa più.
 */
public interface AccessiAssistentiApi {

    /**
     * Titolare di una sessione di PICUS: l'account che sta dando il consenso a un assistente.
     *
     * @param principale principale dell'autenticazione della sessione
     * @return identità e versione delle credenziali; vuoto se il principale non è quello di una sessione di PICUS
     */
    Optional<TitolareSessione> titolare(Object principale);

    /**
     * Verifica che l'account sia ancora attivo e con le credenziali del consenso.
     *
     * @param accountId account del consenso
     * @param versioneCredenziali versione delle credenziali al momento del consenso
     * @return identità verificata; vuoto se l'account è revocato, sconosciuto o ha cambiato password
     */
    Optional<IdentitaAutenticata> verifica(UUID accountId, long versioneCredenziali);

    /**
     * Account di una sessione del browser, con la versione delle credenziali con cui è entrato.
     *
     * @param identita identità verificata all'accesso
     * @param versioneCredenziali versione delle credenziali all'accesso
     */
    record TitolareSessione(IdentitaAutenticata identita, long versioneCredenziali) {}
}
