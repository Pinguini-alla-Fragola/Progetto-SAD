package it.unina.picus.agenti.web;

import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

import org.springframework.http.HttpHeaders;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * Vista della chiamata per i servlet dell'SDK. L'identità proviene dall'attributo verificato dal filtro,
 * quindi i trasporti non hanno bisogno del Bearer, dei cookie o delle intestazioni applicative.
 * Conserva Origin e Host per la validazione dell'origine e il corpo già limitato dal filtro.
 */
final class RichiestaTrasportoMcp extends HttpServletRequestWrapper {

    private static final List<String> AMMESSE = List.of(HttpHeaders.ORIGIN, HttpHeaders.HOST, HttpHeaders.ACCEPT,
            HttpHeaders.CONTENT_TYPE, HttpHeaders.CONTENT_LENGTH, ProtocolloMcp.INTESTAZIONE_VERSIONE,
            "Mcp-Method", "Mcp-Name");

    RichiestaTrasportoMcp(HttpServletRequest richiesta) {
        super(richiesta);
    }

    private static boolean ammessa(String nome) {
        return AMMESSE.stream().anyMatch(chiave -> chiave.equalsIgnoreCase(nome));
    }

    @Override
    public String getHeader(String nome) {
        return ammessa(nome) ? super.getHeader(nome) : null;
    }

    @Override
    public Enumeration<String> getHeaders(String nome) {
        return ammessa(nome) ? super.getHeaders(nome) : Collections.emptyEnumeration();
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        return Collections.enumeration(Collections.list(super.getHeaderNames()).stream()
                .filter(RichiestaTrasportoMcp::ammessa).toList());
    }

    @Override
    public Cookie[] getCookies() {
        return null;
    }
}
