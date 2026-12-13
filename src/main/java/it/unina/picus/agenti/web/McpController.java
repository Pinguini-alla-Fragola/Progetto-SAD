package it.unina.picus.agenti.web;

import java.io.IOException;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Endpoint MCP: passa la richiesta, già autenticata e controllata dalla sua catena di sicurezza, al server MCP. GET e
 * DELETE ricevono {@code 405}: il server non ha sessioni né flussi da riprendere.
 */
@RestController
class McpController {

    private final ServerMcp server;

    McpController(ServerMcp server) {
        this.server = server;
    }

    @RequestMapping(path = IndirizziAssistenti.PERCORSO_MCP,
            method = {RequestMethod.GET, RequestMethod.POST, RequestMethod.DELETE})
    void mcp(HttpServletRequest richiesta, HttpServletResponse risposta) throws IOException, ServletException {
        server.servi(richiesta, risposta);
    }
}
