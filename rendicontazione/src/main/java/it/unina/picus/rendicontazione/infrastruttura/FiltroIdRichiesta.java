package it.unina.picus.rendicontazione.infrastruttura;

import java.io.IOException;
import java.util.regex.Pattern;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Riporta nei log l'{@code X-Request-Id} che PICUS assegna alla richiesta dell'utente, così una richiesta si segue
 * nei log dei due processi anche senza il collettore delle tracce. Valori non ammessi vengono ignorati.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FiltroIdRichiesta extends OncePerRequestFilter {

    /** Header con l'identificativo della richiesta. */
    public static final String HEADER = "X-Request-Id";
    /** Chiave del valore nei log strutturati. */
    public static final String CHIAVE_LOG = "request.id";

    private static final Pattern AMMESSO = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta, FilterChain catena)
        throws ServletException, IOException {
        String id = richiesta.getHeader(HEADER);
        if (id == null || !AMMESSO.matcher(id).matches()) {
            catena.doFilter(richiesta, risposta);
            return;
        }
        risposta.setHeader(HEADER, id);
        MDC.put(CHIAVE_LOG, id);
        try {
            catena.doFilter(richiesta, risposta);
        } finally {
            MDC.remove(CHIAVE_LOG);
        }
    }
}
