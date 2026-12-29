package it.unina.picus.rendicontazioneremota.web;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.InoltroRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.RendicontazioneNonDisponibileException;
import it.unina.picus.rendicontazioneremota.interno.applicazione.RichiestaInoltrata;
import it.unina.picus.rendicontazioneremota.interno.applicazione.RispostaInoltrata;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Con l'interruttore acceso risponde a tutte le API del monitoraggio al posto dei controller locali, inoltrandole al
 * servizio. Prima di arrivare qui la richiesta ha già passato i filtri di PICUS: sessione, CSRF, limiti, ruoli del
 * percorso ({@code RegoleHttpMonitoraggio}), sblocco delle impostazioni del Banco e registro delle operazioni, che
 * annota l'esito ricevuto dal servizio. Il parametro {@link IdentitaAutenticata} verifica ancora la sessione, come
 * nei controller locali: un account revocato non arriva al servizio. Si inoltrano solo i metodi del contratto (GET,
 * HEAD, POST e PUT): gli altri non arrivano al servizio, e PICUS risponde da sé 405 o, per OPTIONS, l'elenco dei
 * metodi ammessi.
 */
@RestController
@ConditionalOnProperty(name = ImpostazioniRendicontazione.PROPRIETA_INOLTRO_REMOTO, havingValue = "true")
class InoltroController {

    private final InoltroRendicontazione inoltro;

    InoltroController(InoltroRendicontazione inoltro) {
        this.inoltro = inoltro;
    }

    @RequestMapping(path = "/api/monitoraggio/**",
            method = {RequestMethod.GET, RequestMethod.HEAD, RequestMethod.POST, RequestMethod.PUT})
    void inoltra(IdentitaAutenticata attore, HttpServletRequest richiesta, HttpServletResponse risposta)
            throws IOException, HttpMediaTypeNotSupportedException {
        String percorso = richiesta.getRequestURI().substring(richiesta.getContextPath().length());
        boolean conCorpo = !"GET".equals(richiesta.getMethod()) && !"HEAD".equals(richiesta.getMethod());
        if (conCorpo) {
            verificaJson(richiesta.getContentType());
        }
        InputStream corpo = conCorpo ? richiesta.getInputStream() : null;
        RichiestaInoltrata inoltrata = new RichiestaInoltrata(richiesta.getMethod(), percorso,
                richiesta.getQueryString(), intestazioni(richiesta), corpo,
                conCorpo ? richiesta.getContentLengthLong() : -1);
        try (RispostaInoltrata servizio = inoltro.inoltra(attore, inoltrata)) {
            risposta.setStatus(servizio.stato());
            servizio.intestazioni().forEach((nome, valori) -> {
                risposta.setHeader(nome, valori.getFirst());
                valori.stream().skip(1).forEach(valore -> risposta.addHeader(nome, valore));
            });
            servizio.corpo().transferTo(risposta.getOutputStream());
        }
    }

    @ExceptionHandler(RendicontazioneNonDisponibileException.class)
    ResponseEntity<ErroreApi> nonDisponibile() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER,
                        String.valueOf(RendicontazioneNonDisponibileException.RIPROVA_DOPO_SECONDI))
                .body(new ErroreApi(HttpStatus.SERVICE_UNAVAILABLE.name(),
                        RendicontazioneNonDisponibileException.MESSAGGIO, Map.of()));
    }

    /**
     * Il contratto prevede solo scritture in JSON. Un modulo o un caricamento non passa dal limite comune del corpo:
     * si leggerebbe durante l'inoltro, e un errore di chi lo invia sembrerebbe un guasto del servizio.
     */
    private static void verificaJson(String contentType) throws HttpMediaTypeNotSupportedException {
        MediaType tipo;
        try {
            tipo = contentType == null ? null : MediaType.parseMediaType(contentType);
        } catch (InvalidMediaTypeException e) {
            throw new HttpMediaTypeNotSupportedException(e.getMessage());
        }
        if (!MediaType.APPLICATION_JSON.includes(tipo)) {
            throw new HttpMediaTypeNotSupportedException(tipo, List.of(MediaType.APPLICATION_JSON));
        }
    }

    private static Map<String, List<String>> intestazioni(HttpServletRequest richiesta) {
        Map<String, List<String>> intestazioni = new LinkedHashMap<>();
        for (String nome : Collections.list(richiesta.getHeaderNames())) {
            intestazioni.put(nome, Collections.list(richiesta.getHeaders(nome)));
        }
        return intestazioni;
    }
}
