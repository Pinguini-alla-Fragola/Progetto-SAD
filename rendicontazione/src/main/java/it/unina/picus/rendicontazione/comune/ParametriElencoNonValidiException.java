package it.unina.picus.rendicontazione.comune;

import java.io.Serial;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Pagina, dimensione, testo cercato o filtro di un elenco non ammessi: la risposta indica i campi da correggere. */
public class ParametriElencoNonValidiException extends RuntimeException {

    /** Messaggio della risposta {@code 400}, uguale per tutti gli elenchi. */
    public static final String MESSAGGIO = "Controlla i parametri dell'elenco";

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient Map<String, String> campi;

    /**
     * @param campi parametri da correggere con il loro messaggio
     */
    public ParametriElencoNonValidiException(Map<String, String> campi) {
        super("Parametri dell'elenco non validi");
        this.campi = Map.copyOf(campi);
    }

    /** @return parametri da correggere con il loro messaggio */
    public Map<String, String> campi() {
        return campi;
    }

    /** @return risposta {@code 400} con i parametri da correggere */
    public ResponseEntity<ErroreApi> risposta() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, MESSAGGIO, campi);
    }
}
