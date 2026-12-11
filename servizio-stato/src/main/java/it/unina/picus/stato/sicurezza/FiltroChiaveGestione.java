package it.unina.picus.stato.sicurezza;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Riconosce il team dal token condiviso, inviato come {@code Authorization: Bearer}. Agisce solo sulle API di
 * gestione ({@code /gestione/incidenti} e {@code /gestione/manutenzioni}): senza token valido risponde 401 e la
 * richiesta non arriva al controller. La pagina di gestione non contiene dati e si apre senza token. Il confronto
 * avviene tra impronte SHA-256, in tempo costante. Il servizio non ha utenti: chi supera il controllo ha il solo
 * permesso {@link #PERMESSO}.
 */
final class FiltroChiaveGestione extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(FiltroChiaveGestione.class);
    static final String PERMESSO = "GESTIONE_STATO";
    private static final List<String> PREFISSI_API = List.of("/gestione/incidenti", "/gestione/manutenzioni");
    private static final String SCHEMA = "Bearer ";

    /** Assente quando la gestione è disattivata: in quel caso nessun token è valido. */
    private final byte[] impronta;

    FiltroChiaveGestione(String token) {
        this.impronta = token.isEmpty() ? null : sha256(token);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        var percorso = request.getServletPath();
        return PREFISSI_API.stream().noneMatch(percorso::startsWith);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain catena)
            throws ServletException, IOException {
        if (!tokenValido(request.getHeader(HttpHeaders.AUTHORIZATION))) {
            // Mai l'intestazione né il token: solo cosa è stato chiesto e da dove, per vedere errori e tentativi.
            LOG.warn("Gestione: accesso negato {} {} da {}", request.getMethod(), request.getServletPath(),
                    request.getRemoteAddr());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "team", null, List.of(new SimpleGrantedAuthority(PERMESSO))));
        catena.doFilter(request, response);
    }

    private boolean tokenValido(String intestazione) {
        if (impronta == null || intestazione == null || !intestazione.regionMatches(true, 0, SCHEMA, 0, SCHEMA.length())) {
            return false;
        }
        return MessageDigest.isEqual(impronta, sha256(intestazione.substring(SCHEMA.length()).strip()));
    }

    private static byte[] sha256(String valore) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(valore.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 non disponibile", e);
        }
    }
}
