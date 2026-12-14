package it.unina.picus.rendicontazione.web;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import it.unina.picus.rendicontazione.comune.Ruolo;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Ruoli richiesti dai percorsi della rendicontazione, con le stesse regole e nello stesso ordine di PICUS: operatori e
 * OPT compilano e rettificano la propria scheda; il Banco legge e scarica le schede, riepiloga i trimestri e decide le
 * regole delle rettifiche. Il ruolo è quello del token firmato da PICUS; un ruolo non ammesso riceve {@code 403} senza
 * corpo prima che la richiesta arrivi al controller, come nel monolite. Lo sblocco delle impostazioni del Banco resta
 * a PICUS, che lo controlla prima di inoltrare. Che una scheda sia di chi la chiede lo controllano i casi d'uso.
 */
class RegoleAccessoHttp extends OncePerRequestFilter {

    private static final String SCHEDE = SchedeController.PERCORSO;
    private static final PathPatternParser PERCORSI = PathPatternParser.defaultInstance;
    private static final Set<Ruolo> COMPILATORI = Set.of(Ruolo.OPERATORE, Ruolo.OPT);
    private static final Set<Ruolo> TUTTI = Set.of(Ruolo.BANCO, Ruolo.OPERATORE, Ruolo.OPT);
    private static final Set<Ruolo> BANCO = Set.of(Ruolo.BANCO);

    /** Prima regola che corrisponde alla richiesta, come in Spring Security. */
    private static final List<Regola> REGOLE = List.of(
            new Regola(null, BANCO, "/api/monitoraggio/configurazione-opt", "/api/monitoraggio/configurazione-schede",
                    FigureProfessionaliController.PERCORSO),
            new Regola(null, BANCO, "/api/monitoraggio/trimestri/**"),
            new Regola(HttpMethod.POST, COMPILATORI, SCHEDE),
            new Regola(HttpMethod.PUT, COMPILATORI, SCHEDE + "/*"),
            new Regola(HttpMethod.GET, COMPILATORI, SCHEDE + "/modulo", SCHEDE + "/mie"),
            new Regola(HttpMethod.GET, TUTTI, SCHEDE + "/*", SCHEDE + "/*/excel"));

    @Override
    protected boolean shouldNotFilter(HttpServletRequest richiesta) {
        return !percorso(richiesta).startsWith("/api/monitoraggio");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta, FilterChain catena)
            throws ServletException, IOException {
        PathContainer percorso = PathContainer.parsePath(percorso(richiesta));
        for (Regola regola : REGOLE) {
            if (regola.corrisponde(richiesta.getMethod(), percorso)) {
                if (!regola.ruoli().contains(ruolo())) {
                    risposta.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    return;
                }
                break;
            }
        }
        catena.doFilter(richiesta, risposta);
    }

    private static String percorso(HttpServletRequest richiesta) {
        return richiesta.getRequestURI().substring(richiesta.getContextPath().length());
    }

    /** Ruolo del token dell'utente; {@code null} se manca o non è un ruolo di PICUS. */
    private static Ruolo ruolo() {
        Authentication autenticazione = SecurityContextHolder.getContext().getAuthentication();
        if (autenticazione == null || !(autenticazione.getPrincipal() instanceof Jwt token)) {
            return null;
        }
        String ruolo = token.getClaimAsString("ruolo");
        for (Ruolo noto : Ruolo.values()) {
            if (noto.name().equals(ruolo)) {
                return noto;
            }
        }
        return null;
    }

    /**
     * Ruoli ammessi su alcuni percorsi.
     *
     * @param metodo metodo HTTP; {@code null} per tutti
     * @param ruoli ruoli ammessi
     * @param modelli percorsi della regola
     */
    private record Regola(HttpMethod metodo, Set<Ruolo> ruoli, List<PathPattern> percorsi) {

        Regola(HttpMethod metodo, Set<Ruolo> ruoli, String... modelli) {
            this(metodo, ruoli, Arrays.stream(modelli).map(PERCORSI::parse).toList());
        }

        boolean corrisponde(String metodoRichiesta, PathContainer percorso) {
            return (metodo == null || metodo.matches(metodoRichiesta))
                    && percorsi.stream().anyMatch(modello -> modello.matches(percorso));
        }
    }
}
