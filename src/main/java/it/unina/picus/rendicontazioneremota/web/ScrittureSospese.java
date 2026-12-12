package it.unina.picus.rendicontazioneremota.web;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;
import it.unina.picus.shared.ErroreApi;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Durante il travaso dei dati tra PICUS e il servizio ({@code scripts/rendicontazione}) nessuno deve scrivere schede
 * o regole: con {@code picus.rendicontazione.scritture-sospese} attivo, invii, rettifiche e regole ricevono 503 su
 * entrambi i percorsi, locale e remoto. Le letture e i download continuano. Il controllo arriva dopo i filtri di
 * sicurezza: chi non ha accesso riceve comunque 401 o 403, e il registro annota il 503.
 */
@Component
class ScrittureSospese implements WebMvcConfigurer, HandlerInterceptor {

    static final String MESSAGGIO =
            "Le modifiche alla rendicontazione sono sospese per qualche minuto per manutenzione: riprova più tardi.";
    static final int RIPROVA_DOPO_SECONDI = 60;
    private static final Set<String> SCRITTURE = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final ImpostazioniRendicontazione impostazioni;
    private final JsonMapper json;

    ScrittureSospese(ImpostazioniRendicontazione impostazioni, JsonMapper json) {
        this.impostazioni = impostazioni;
        this.json = json;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        registro.addInterceptor(this).addPathPatterns("/api/monitoraggio/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest richiesta, HttpServletResponse risposta, Object gestore)
            throws IOException {
        if (!impostazioni.scrittureSospese() || !SCRITTURE.contains(richiesta.getMethod())) {
            return true;
        }
        risposta.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        risposta.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(RIPROVA_DOPO_SECONDI));
        risposta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        risposta.setCharacterEncoding("UTF-8");
        json.writeValue(risposta.getOutputStream(),
                new ErroreApi(HttpStatus.SERVICE_UNAVAILABLE.name(), MESSAGGIO, Map.of()));
        return false;
    }
}
