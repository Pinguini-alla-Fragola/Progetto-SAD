package it.unina.picus.comunicazioni.web;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.interno.applicazione.ImpostazioneLetturaCambiataException;
import it.unina.picus.comunicazioni.interno.applicazione.ServizioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneLettura;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Impostazione del Banco su come OPT e operatori confermano di aver letto una comunicazione: con il pulsante o appena
 * la aprono. Si legge e si cambia dalle impostazioni sbloccate.
 */
@RestController
@RequestMapping(value = ImpostazioneLetturaController.PERCORSO, produces = MediaType.APPLICATION_JSON_VALUE)
class ImpostazioneLetturaController {

    static final String PERCORSO = "/api/comunicazioni/lettura";

    private final ServizioImpostazioneLettura servizio;

    ImpostazioneLetturaController(ServizioImpostazioneLettura servizio) {
        this.servizio = servizio;
    }

    @GetMapping
    LetturaJson leggi(IdentitaAutenticata attore) {
        return LetturaJson.da(servizio.leggi(attore));
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> aggiorna(@RequestBody ModificaLetturaJson corpo, IdentitaAutenticata attore) {
        if (corpo.confermaAllApertura() == null) {
            return nonValida("confermaAllApertura", ModificaLetturaJson.BOOLEANO);
        }
        if (corpo.versioneRecord() == null || corpo.versioneRecord() < 0) {
            return nonValida("versioneRecord", ModificaLetturaJson.REVISIONE);
        }
        servizio.aggiorna(attore, corpo.confermaAllApertura(), corpo.versioneRecord());
        return ResponseEntity.ok(LetturaJson.da(servizio.leggi(attore)));
    }

    @ExceptionHandler(ImpostazioneLetturaCambiataException.class)
    ResponseEntity<ErroreApi> cambiata(ImpostazioneLetturaCambiataException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    private static ResponseEntity<ErroreApi> nonValida(String campo, String messaggio) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla l'impostazione", Map.of(campo, messaggio));
    }

    /**
     * Modifica dell'impostazione. La revisione è un intero: un numero con decimali o un testo danno 400.
     *
     * @param confermaAllApertura {@code true} per confermare la lettura all'apertura, {@code false} per il pulsante
     * @param versioneRecord revisione letta, che il Banco modifica
     */
    @JsonRigoroso(campo = "lettura", messaggio = "Usa solo i campi confermaAllApertura e versioneRecord.")
    record ModificaLetturaJson(@FormatoJson(ModificaLetturaJson.BOOLEANO) Boolean confermaAllApertura,
            @FormatoJson(ModificaLetturaJson.REVISIONE) Long versioneRecord) {

        static final String BOOLEANO = "Indica se la lettura si conferma all'apertura.";
        static final String REVISIONE = "Indica la revisione letta, come intero non negativo.";
    }

    /**
     * Impostazione per il Banco.
     *
     * @param confermaAllApertura {@code true} se la lettura si conferma appena chi riceve la comunicazione la apre
     * @param versioneRecord revisione da indicare per cambiarla
     * @param aggiornataIl istante dell'ultima modifica, {@code null} se vale quella iniziale
     */
    record LetturaJson(boolean confermaAllApertura, long versioneRecord, Instant aggiornataIl) {

        static LetturaJson da(ImpostazioneLettura impostazione) {
            return new LetturaJson(impostazione.confermaAllApertura(), impostazione.versioneRecord(),
                    impostazione.aggiornataIl());
        }
    }
}
