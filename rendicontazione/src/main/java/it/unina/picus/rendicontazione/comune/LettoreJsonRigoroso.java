package it.unina.picus.rendicontazione.comune;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.Nulls;

import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;

/**
 * Unico modo con cui le API leggono un corpo JSON in un record annotato con {@link JsonRigoroso}. Oltre alle regole
 * globali (chiavi duplicate, contenuto dopo il JSON) rifiuta campi sconosciuti, numeri con decimali al posto di
 * interi, testi al posto di numeri, booleani o enumerazioni, numeri o booleani al posto di testi, nomi di costanti
 * non esatti (anche solo per spazi ai bordi) ed elementi {@code null} nelle liste. Un errore
 * diventa una {@link DatiJsonNonValidiException} sul campo indicato dal record, senza il messaggio del parser; un
 * corpo illeggibile, per esempio con una chiave ripetuta, non indica alcun campo.
 *
 * <p>I controller ricevono il record con {@code @RequestBody} o {@code @RequestPart}; chi deve controllare
 * l'accesso prima di leggere il corpo usa {@link #leggiFacoltativo}.</p>
 */
@Component
public final class LettoreJsonRigoroso {

    private static final MediaType JSON_DERIVATO = new MediaType("application", "*+json");

    private final ObjectMapper rigoroso;

    /**
     * Parte dal mapper dell'applicazione, con le sue regole globali, e aggiunge i controlli sui tipi.
     *
     * @param json mapper JSON dell'applicazione
     */
    public LettoreJsonRigoroso(JsonMapper json) {
        this.rigoroso = json.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .addModule(new SimpleModule("picus-enum-nome-esatto").setDeserializerModifier(new EnumConNomeEsatto()))
                .changeDefaultNullHandling(regola -> regola.withContentNulls(Nulls.FAIL))
                .withCoercionConfig(LogicalType.Textual, config -> config
                        .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .build();
    }

    /**
     * Legge un corpo JSON obbligatorio.
     *
     * @param corpo contenuto ricevuto
     * @param tipo record annotato con {@link JsonRigoroso}
     * @param <T> tipo del record
     * @return record letto, mai {@code null}
     * @throws DatiJsonNonValidiException se il corpo non rispetta la forma del record
     */
    public <T> T leggi(InputStream corpo, Class<T> tipo) {
        verificaRegole(tipo);
        T letto;
        try {
            letto = rigoroso.readValue(corpo, tipo);
        } catch (JacksonException ex) {
            if (illeggibile(ex)) {
                throw DatiJsonNonValidiException.illeggibile();
            }
            CampoJson campo = CampoJson.del(tipo, ex.getPath());
            throw new DatiJsonNonValidiException(campo.chiave(), campo.messaggio());
        }
        if (letto == null) {
            throw DatiJsonNonValidiException.illeggibile();
        }
        return letto;
    }

    /**
     * Legge il corpo facoltativo di un comando dopo i controlli di accesso, che così precedono gli errori di formato.
     *
     * @param richiesta richiesta HTTP in corso
     * @param tipo record annotato con {@link JsonRigoroso}
     * @param <T> tipo del record
     * @return record letto, oppure {@code null} se la richiesta non ha corpo
     * @throws ResponseStatusException 415 se il corpo non è dichiarato JSON
     * @throws DatiJsonNonValidiException se il corpo non rispetta la forma del record
     */
    public <T> T leggiFacoltativo(HttpServletRequest richiesta, Class<T> tipo) {
        try {
            var corpo = new BufferedInputStream(richiesta.getInputStream());
            corpo.mark(1);
            if (corpo.read() == -1) {
                return null;
            }
            corpo.reset();
            if (!dichiaratoJson(richiesta.getContentType())) {
                throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
            }
            return leggi(corpo, tipo);
        } catch (IOException ex) {
            throw DatiJsonNonValidiException.illeggibile();
        }
    }

    /**
     * Indica se il convertitore HTTP deve usare questo lettore per il tipo richiesto dal controller.
     *
     * @param tipo tipo del parametro
     * @return vero per i record annotati con {@link JsonRigoroso}
     */
    static boolean gestisce(Class<?> tipo) {
        return tipo.isAnnotationPresent(JsonRigoroso.class);
    }

    /**
     * Errore che non riguarda un campo: JSON malformato o troncato, chiave ripetuta, contenuto dopo il JSON, corpo
     * vuoto o che non è un oggetto. Un numero fuori dall'intervallo del campo resta invece un errore sul campo.
     */
    private static boolean illeggibile(JacksonException ex) {
        return ex.getPath().isEmpty()
                || ex instanceof StreamReadException && !(ex instanceof InputCoercionException);
    }

    private static boolean dichiaratoJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            MediaType tipo = MediaType.parseMediaType(contentType);
            return MediaType.APPLICATION_JSON.includes(tipo) || JSON_DERIVATO.includes(tipo);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static void verificaRegole(Class<?> tipo) {
        if (!gestisce(tipo)) {
            throw new IllegalArgumentException("Il tipo " + tipo.getName() + " non è annotato con @JsonRigoroso");
        }
    }
}
