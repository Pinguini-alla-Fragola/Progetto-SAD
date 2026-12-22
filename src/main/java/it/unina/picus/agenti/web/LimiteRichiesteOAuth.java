package it.unina.picus.agenti.web;

import java.io.IOException;
import java.time.Clock;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import it.unina.picus.shared.OrigineRichiesta;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Limita per IP la catena OAuth prima che Spring possa richiedere il documento di un client pubblico. */
final class LimiteRichiesteOAuth extends OncePerRequestFilter {
    private final LimitiChiamate<String> limiti;

    LimiteRichiesteOAuth(Clock clock) {
        limiti = new LimitiChiamate<>(clock, 180);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta, FilterChain catena)
            throws ServletException, IOException {
        String ip = OrigineRichiesta.di(richiesta.getRemoteAddr());
        var permesso = limiti.prenota(ip);
        if (permesso.isEmpty()) {
            risposta.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(limiti.attesaSecondi(ip)));
            risposta.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            return;
        }
        try {
            catena.doFilter(richiesta, risposta);
        } finally {
            permesso.get().rilascia();
        }
    }
}
