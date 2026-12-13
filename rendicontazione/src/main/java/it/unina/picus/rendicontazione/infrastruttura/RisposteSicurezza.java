package it.unina.picus.rendicontazione.infrastruttura;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Risposte 401 e 403 nel formato JSON degli errori di PICUS ({@code codice}, {@code messaggio}, {@code campi}), così
 * il browser riceve lo stesso corpo con o senza l'inoltro al servizio. Il motivo tecnico del rifiuto non esce mai.
 */
@Component
public class RisposteSicurezza {

    static final String NON_AUTENTICATO = "Sessione scaduta o non valida: accedi di nuovo.";
    static final String NEGATO = "Non hai i permessi per questa operazione.";

    private final JsonMapper json;

    /**
     * @param json serializzatore JSON dell'applicazione
     */
    public RisposteSicurezza(JsonMapper json) {
        this.json = json;
    }

    /**
     * Richiesta senza token valido.
     *
     * @param richiesta richiesta rifiutata
     * @param risposta risposta da scrivere
     * @param motivo motivo del rifiuto, non mostrato
     * @throws IOException se la risposta non si scrive
     */
    public void nonAutenticato(HttpServletRequest richiesta, HttpServletResponse risposta,
                               AuthenticationException motivo) throws IOException {
        scrivi(risposta, HttpStatus.UNAUTHORIZED, NON_AUTENTICATO);
    }

    /**
     * Token valido ma ruolo senza permesso.
     *
     * @param richiesta richiesta rifiutata
     * @param risposta risposta da scrivere
     * @param motivo motivo del rifiuto, non mostrato
     * @throws IOException se la risposta non si scrive
     */
    public void negato(HttpServletRequest richiesta, HttpServletResponse risposta, AccessDeniedException motivo)
        throws IOException {
        scrivi(risposta, HttpStatus.FORBIDDEN, NEGATO);
    }

    private void scrivi(HttpServletResponse risposta, HttpStatus stato, String messaggio) throws IOException {
        risposta.setStatus(stato.value());
        risposta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        risposta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        json.writeValue(risposta.getOutputStream(),
            Map.of("codice", stato.name(), "messaggio", messaggio, "campi", Map.of()));
    }
}
