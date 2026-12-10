package it.unina.picus.shared;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/**
 * Regole di accesso dei percorsi che il Banco usa solo con le impostazioni sbloccate ({@link SbloccoImpostazioni}).
 * Ogni modulo le applica ai propri percorsi nelle sue {@link RegoleHttpModulo}, prima delle regole per ruolo: così
 * {@code SecurityConfig} non conosce gli URL dei moduli. Il Banco respinto da queste regole riceve il codice
 * {@value SbloccoImpostazioni#CODICE_BLOCCATE}, e l'interfaccia chiede lo sblocco.
 */
@Component
public class AccessiImpostazioniBanco {

    private static final String RUOLO_BANCO = "ROLE_BANCO";
    private static final AuthenticationTrustResolver FIDUCIA = new AuthenticationTrustResolverImpl();

    private final SbloccoImpostazioni sblocco;

    AccessiImpostazioniBanco(SbloccoImpostazioni sblocco) {
        this.sblocco = sblocco;
    }

    /**
     * Impostazioni del Banco e registro delle operazioni: solo il Banco, e solo con la chiave dello sblocco
     * dell'apertura in corso.
     *
     * @return la regola da passare ad {@code access(...)}
     */
    public AuthorizationManager<RequestAuthorizationContext> soloBancoSbloccato() {
        return (autenticazione, contesto) ->
                new DecisioneSblocco(banco(autenticazione.get()) && sblocco.consente(contesto.getRequest()));
    }

    /**
     * Dati di ogni account, come le passkey: ogni account autenticato, il Banco solo con la chiave dello sblocco
     * dell'apertura in corso. Una passkey del Banco apre le impostazioni: senza questo vincolo chi conosce solo la
     * password dell'account ne registrerebbe una e salterebbe la password delle impostazioni.
     *
     * @return la regola da passare ad {@code access(...)}
     */
    public AuthorizationManager<RequestAuthorizationContext> ogniAccountBancoSbloccato() {
        return (autenticazione, contesto) -> {
            Authentication account = autenticazione.get();
            return new DecisioneSblocco(FIDUCIA.isAuthenticated(account)
                    && (!banco(account) || sblocco.consente(contesto.getRequest())));
        };
    }

    /** Se l'accesso è stato negato da una delle regole dello sblocco. */
    static boolean negatoDalloSblocco(AccessDeniedException eccezione) {
        return eccezione instanceof AuthorizationDeniedException negato
                && negato.getAuthorizationResult() instanceof DecisioneSblocco;
    }

    static boolean banco(Authentication autenticazione) {
        return autenticazione != null && autenticazione.isAuthenticated()
                && autenticazione.getAuthorities().stream().anyMatch(a -> RUOLO_BANCO.equals(a.getAuthority()));
    }

    /** Decisione delle regole dello sblocco: il gestore degli accessi negati la riconosce dal tipo. */
    static final class DecisioneSblocco extends AuthorizationDecision {

        DecisioneSblocco(boolean concessa) {
            super(concessa);
        }
    }
}
