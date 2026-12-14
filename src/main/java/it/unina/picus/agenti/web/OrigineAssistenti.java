package it.unina.picus.agenti.web;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Controllo dell'intestazione {@code Origin} sull'endpoint MCP, prima di ogni altro controllo: il protocollo lo chiede
 * contro il DNS rebinding. Gli assistenti chiamano da un server o da un'app, senza {@code Origin}; una pagina web può
 * chiamare solo se è di PICUS. Le altre ricevono {@code 403}.
 */
final class OrigineAssistenti extends OncePerRequestFilter {

    private final String ammessa;

    OrigineAssistenti(String ammessa) {
        this.ammessa = ammessa;
    }

    /**
     * @param indirizzo indirizzo pubblico di PICUS
     * @return la sua origine: schema, host e porta se non è quella predefinita
     */
    static String di(String indirizzo) {
        URI uri = URI.create(indirizzo.strip());
        String schema = uri.getScheme().toLowerCase(Locale.ROOT);
        String porta = uri.getPort() < 0 ? "" : ":" + uri.getPort();
        return schema + "://" + uri.getHost().toLowerCase(Locale.ROOT) + porta;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest richiesta, HttpServletResponse risposta, FilterChain catena)
            throws ServletException, IOException {
        String origine = richiesta.getHeader(HttpHeaders.ORIGIN);
        if (origine != null && !ammessa.equalsIgnoreCase(origine.strip())) {
            risposta.sendError(HttpStatus.FORBIDDEN.value(), "Origine non ammessa");
            return;
        }
        catena.doFilter(richiesta, risposta);
    }
}
