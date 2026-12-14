package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

@Tag("unit")
@DisplayName("Regole dello sblocco delle impostazioni del Banco applicate dai moduli")
class AccessiImpostazioniBancoTest {

    private static final Authentication BANCO = autenticato("ROLE_BANCO");
    private static final Authentication OPT = autenticato("ROLE_OPT");
    private static final Authentication ANONIMO = new AnonymousAuthenticationToken("chiave", "anonimo",
            AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

    @Test
    @DisplayName("Impostazioni e registro: solo il Banco con lo sblocco in corso")
    void soloBancoSbloccato() {
        var bloccate = new AccessiImpostazioniBanco(richiesta -> false).soloBancoSbloccato();
        var sbloccate = new AccessiImpostazioniBanco(richiesta -> true).soloBancoSbloccato();

        assertThat(esito(bloccate, BANCO).isGranted()).as("Banco senza sblocco").isFalse();
        assertThat(esito(sbloccate, BANCO).isGranted()).as("Banco con sblocco").isTrue();
        assertThat(esito(sbloccate, OPT).isGranted()).as("altro account con sblocco").isFalse();
        assertThat(esito(sbloccate, ANONIMO).isGranted()).as("anonimo con sblocco").isFalse();
    }

    @Test
    @DisplayName("Passkey dell'account: ogni account autenticato, il Banco solo con lo sblocco")
    void ogniAccountBancoSbloccato() {
        var bloccate = new AccessiImpostazioniBanco(richiesta -> false).ogniAccountBancoSbloccato();
        var sbloccate = new AccessiImpostazioniBanco(richiesta -> true).ogniAccountBancoSbloccato();

        assertThat(esito(bloccate, OPT).isGranted()).as("altro account senza sblocco").isTrue();
        assertThat(esito(bloccate, BANCO).isGranted()).as("Banco senza sblocco").isFalse();
        assertThat(esito(bloccate, ANONIMO).isGranted()).as("anonimo senza sblocco").isFalse();
        assertThat(esito(sbloccate, BANCO).isGranted()).as("Banco con sblocco").isTrue();
    }

    @Test
    @DisplayName("Il gestore degli accessi negati riconosce solo i rifiuti dello sblocco")
    void negatoDalloSblocco() {
        var rifiuto = esito(new AccessiImpostazioniBanco(richiesta -> false).soloBancoSbloccato(), BANCO);

        assertThat(AccessiImpostazioniBanco.negatoDalloSblocco(new AuthorizationDeniedException("negato", rifiuto)))
                .as("rifiuto dello sblocco").isTrue();
        assertThat(AccessiImpostazioniBanco.negatoDalloSblocco(
                new AuthorizationDeniedException("negato", new AuthorizationDecision(false))))
                .as("altro rifiuto di autorizzazione").isFalse();
        assertThat(AccessiImpostazioniBanco.negatoDalloSblocco(new AccessDeniedException("csrf")))
                .as("accesso negato senza decisione").isFalse();
    }

    private static AuthorizationResult esito(AuthorizationManager<RequestAuthorizationContext> regola,
                                             Authentication account) {
        Supplier<Authentication> autenticazione = () -> account;
        return regola.authorize(autenticazione, new RequestAuthorizationContext(new MockHttpServletRequest()));
    }

    private static Authentication autenticato(String ruolo) {
        return UsernamePasswordAuthenticationToken.authenticated("account", null,
                AuthorityUtils.createAuthorityList(ruolo));
    }
}
