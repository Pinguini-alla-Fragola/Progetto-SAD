package it.unina.picus.utenze.web;

import java.io.IOException;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.shared.ControlloSessione;
import it.unina.picus.shared.RichiestaApi;
import it.unina.picus.utenze.api.UtenzeApi;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * A ogni richiesta conferma che l'account della sessione esista ancora, sia attivo e abbia la stessa password
 * dell'accesso: una revoca o un cambio di password chiude la sessione alla richiesta successiva (302 al login per le pagine HTML, 401 per le API,
 * come in {@link RichiestaApi}). Fa parte della catena di Spring Security, subito dopo il caricamento
 * della sessione e prima di CSRF e dei permessi di ruolo: una sessione revocata riceve lo stesso esito
 * qualunque area o metodo la prima richiesta usi.
 *
 * <p>Gli asset statici sono pubblici e non mostrano dati dell'account: per loro la verifica, che legge l'account
 * dal database, non si esegue.</p>
 */
@Component
class VerificaSessioneFilter extends OncePerRequestFilter implements ControlloSessione {

    private static final PathPatternRequestMatcher.Builder PERCORSO = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher ASSET_STATICI = new OrRequestMatcher(
            PERCORSO.matcher("/css/**"),
            PERCORSO.matcher("/js/**"),
            PERCORSO.matcher("/img/**"),
            PERCORSO.matcher("/fonts/**"),
            PERCORSO.matcher("/favicon.ico"));

    private final UtenzeApi utenze;

    VerificaSessioneFilter(UtenzeApi utenze) {
        this.utenze = utenze;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return ASSET_STATICI.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof PrincipalePicus principale)) {
            chain.doFilter(request, response);
            return;
        }

        var corrente = utenze.verificaAccountSessione(principale.accountId(), principale.versioneCredenziali());
        if (corrente.isEmpty()) {
            SecurityContextHolder.clearContext();
            HttpSession sessione = request.getSession(false);
            if (sessione != null) {
                sessione.invalidate();
            }
            if (RichiestaApi.e(request)) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED); // API: 401, nessun redirect
            } else {
                response.sendRedirect(request.getContextPath() + "/login?error");
            }
            return;
        }
        var identita = corrente.orElseThrow();
        request.setAttribute(IdentitaResolver.ATTRIBUTO_IDENTITA, identita);
        // I matcher di sicurezza devono vedere il ruolo corrente prima del binding HTTP.
        var aggiornata = UsernamePasswordAuthenticationToken.authenticated(
                new PrincipalePicus(identita.accountId(), identita.ruolo(), principale.versioneCredenziali()), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + identita.ruolo().name())));
        aggiornata.setDetails(auth.getDetails());
        SecurityContextHolder.getContext().setAuthentication(aggiornata);
        chain.doFilter(request, response);
    }
}
