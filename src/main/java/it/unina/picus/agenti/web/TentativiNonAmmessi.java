package it.unina.picus.agenti.web;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;

import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.agenti.interno.applicazione.ServizioClientAssistenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti.StatoClient;
import it.unina.picus.utenze.api.AccessiAssistentiApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Davanti alla richiesta di autorizzazione di una persona collegata: un assistente non ammesso dal Banco non arriva a
 * un errore tecnico ma alla pagina del consenso, che spiega cosa succede. Il tentativo resta al Banco in «Da
 * decidere»; un assistente ammesso ma spento dal Banco non lascia tentativi.
 */
final class TentativiNonAmmessi extends OncePerRequestFilter {

    /** Parametro della pagina del consenso per un assistente non ancora ammesso. */
    static final String NON_AMMESSO = "non-ammesso";
    /** Parametro della pagina del consenso per un assistente spento dal Banco. */
    static final String SPENTO = "spento";

    private final RequestMatcher percorso;
    private final String paginaConsenso;
    private final ServizioImpostazioniAssistenti impostazioni;
    private final ServizioClientAssistenti client;
    private final AccessiAssistentiApi accessi;

    TentativiNonAmmessi(String percorso, String paginaConsenso, ServizioImpostazioniAssistenti impostazioni,
            ServizioClientAssistenti client, AccessiAssistentiApi accessi) {
        this.percorso = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, percorso);
        this.paginaConsenso = paginaConsenso;
        this.impostazioni = impostazioni;
        this.client = client;
        this.accessi = accessi;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest richiesta) {
        return !percorso.matches(richiesta);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta, FilterChain catena)
            throws ServletException, IOException {
        String clientId = richiesta.getParameter("client_id");
        Optional<IdentitaAutenticata> persona = persona();
        URI indirizzo = indirizzo(clientId);
        if (persona.isEmpty() || indirizzo == null) {
            catena.doFilter(richiesta, risposta);
            return;
        }
        StatoClient stato = impostazioni.statoClient(indirizzo);
        if (stato == StatoClient.AMMESSO) {
            catena.doFilter(richiesta, risposta);
            return;
        }
        if (stato == StatoClient.NON_AMMESSO && !client.registraTentativo(persona.get(), clientId)) {
            catena.doFilter(richiesta, risposta);
            return;
        }
        risposta.sendRedirect(richiesta.getContextPath() + paginaConsenso + "?bloccato="
                + (stato == StatoClient.SPENTO ? SPENTO : NON_AMMESSO));
    }

    private Optional<IdentitaAutenticata> persona() {
        Authentication autenticazione = SecurityContextHolder.getContext().getAuthentication();
        if (autenticazione == null || !autenticazione.isAuthenticated()
                || autenticazione instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return accessi.titolare(autenticazione.getPrincipal()).map(AccessiAssistentiApi.TitolareSessione::identita);
    }

    private static URI indirizzo(String clientId) {
        if (clientId == null || clientId.length() > 2048) {
            return null;
        }
        try {
            return new URI(clientId);
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
