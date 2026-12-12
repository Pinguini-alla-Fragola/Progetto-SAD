package it.unina.picus.rendicontazioneremota.web;

import java.util.Map;

import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import org.springframework.boot.actuate.endpoint.web.annotation.WebEndpoint;
import org.springframework.stereotype.Component;

import it.unina.picus.rendicontazioneremota.interno.applicazione.StatoRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.StatoRendicontazione.Stato;

/**
 * Sonda {@code GET /actuator/rendicontazione} per la pagina di stato ({@code STATO_RENDICONTAZIONE_URL}). Sta fuori da
 * {@code /actuator/health}: l'healthcheck di Docker di PICUS non deve dipendere dal servizio della rendicontazione.
 * Il codice HTTP porta lo stato come lo legge il servizio di stato: 200 operativa, 429 rallentata (avvisi in ritardo),
 * 503 non disponibile.
 */
@Component
@WebEndpoint(id = "rendicontazione")
class SondaRendicontazione {

    static final String PERCORSO = "/actuator/rendicontazione";

    private final StatoRendicontazione stato;

    SondaRendicontazione(StatoRendicontazione stato) {
        this.stato = stato;
    }

    @ReadOperation
    WebEndpointResponse<Map<String, String>> stato() {
        Stato attuale = stato.attuale();
        return new WebEndpointResponse<>(Map.of("status", attuale.name()), attuale.codiceHttp());
    }
}
