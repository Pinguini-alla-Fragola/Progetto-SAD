package it.unina.picus.agenti.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.agenti.interno.applicazione.ImpostazioneAssistentiCambiataException;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Impostazioni del Banco sugli assistenti AI, dalle impostazioni sbloccate: un interruttore per ruolo, spento finché
 * il Banco non lo accende, e i domini dei client che si possono collegare.
 */
@RestController
@RequestMapping(value = ImpostazioniAssistentiController.PERCORSO, produces = MediaType.APPLICATION_JSON_VALUE)
class ImpostazioniAssistentiController {

    static final String PERCORSO = "/api/assistenti/impostazioni";

    private final ServizioImpostazioniAssistenti servizio;

    ImpostazioniAssistentiController(ServizioImpostazioniAssistenti servizio) {
        this.servizio = servizio;
    }

    @GetMapping("/ruoli/{ruolo}")
    RuoloJson ruolo(@PathVariable RuoloUtente ruolo, IdentitaAutenticata attore) {
        return servizio.ruoli(attore).stream().filter(impostazione -> impostazione.ruolo() == ruolo)
                .findFirst().map(RuoloJson::da).orElseThrow();
    }

    @PutMapping(value = "/ruoli/{ruolo}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> aggiornaRuolo(@PathVariable RuoloUtente ruolo, @RequestBody ModificaRuoloJson corpo,
            IdentitaAutenticata attore) {
        if (corpo.attivi() == null) {
            return nonValida("attivi", ModificaRuoloJson.BOOLEANO);
        }
        if (corpo.versioneRecord() == null || corpo.versioneRecord() < 0) {
            return nonValida("versioneRecord", ModificaRuoloJson.REVISIONE);
        }
        return ResponseEntity.ok(RuoloJson.da(servizio.aggiornaRuolo(attore, ruolo, corpo.attivi(),
                corpo.versioneRecord())));
    }

    @GetMapping("/domini")
    List<DominioJson> domini(IdentitaAutenticata attore) {
        return servizio.domini(attore).stream().map(DominioJson::da).toList();
    }

    @PostMapping(value = "/domini", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> aggiungiDominio(@RequestBody NuovoDominioJson corpo, IdentitaAutenticata attore) {
        if (corpo.dominio() == null || corpo.dominio().isBlank()) {
            return nonValida("dominio", NuovoDominioJson.MESSAGGIO);
        }
        try {
            return ResponseEntity.ok(servizio.aggiungiDominio(attore, corpo.dominio()).stream()
                    .map(DominioJson::da).toList());
        } catch (IllegalArgumentException e) {
            return nonValida("dominio", e.getMessage());
        }
    }

    @DeleteMapping("/domini/{host}")
    List<DominioJson> togliDominio(@PathVariable String host, IdentitaAutenticata attore) {
        return servizio.togliDominio(attore, host).stream().map(DominioJson::da).toList();
    }

    @ExceptionHandler(ImpostazioneAssistentiCambiataException.class)
    ResponseEntity<ErroreApi> cambiata(ImpostazioneAssistentiCambiataException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    private static ResponseEntity<ErroreApi> nonValida(String campo, String messaggio) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla l'impostazione", Map.of(campo, messaggio));
    }

    /**
     * Interruttore di un ruolo.
     *
     * @param attivi {@code true} per accendere gli assistenti del ruolo
     * @param versioneRecord revisione letta
     */
    @JsonRigoroso(campo = "assistenti", messaggio = "Usa solo i campi attivi e versioneRecord.")
    record ModificaRuoloJson(@FormatoJson(ModificaRuoloJson.BOOLEANO) Boolean attivi,
            @FormatoJson(ModificaRuoloJson.REVISIONE) Long versioneRecord) {

        static final String BOOLEANO = "Indica se gli assistenti del ruolo sono accesi.";
        static final String REVISIONE = "Indica la revisione letta, come intero non negativo.";
    }

    /**
     * Dominio da ammettere.
     *
     * @param dominio nome di dominio, per esempio {@code assistente.example}
     */
    @JsonRigoroso(campo = "dominio", messaggio = "Usa solo il campo dominio.")
    record NuovoDominioJson(@FormatoJson(NuovoDominioJson.MESSAGGIO) String dominio) {

        static final String MESSAGGIO = "Scrivi il dominio dell'assistente, per esempio assistente.example.";
    }

    /**
     * @param ruolo ruolo
     * @param attivi se gli assistenti del ruolo sono accesi
     * @param versioneRecord revisione da indicare per cambiarlo
     * @param aggiornataIl ultima modifica; {@code null} se vale quella iniziale
     */
    record RuoloJson(RuoloUtente ruolo, boolean attivi, long versioneRecord, Instant aggiornataIl) {

        static RuoloJson da(ImpostazioneRuolo impostazione) {
            return new RuoloJson(impostazione.ruolo(), impostazione.attivi(), impostazione.versioneRecord(),
                    impostazione.aggiornataIl());
        }
    }

    /**
     * @param host dominio ammesso
     * @param aggiuntoIl quando il Banco l'ha ammesso
     */
    record DominioJson(String host, Instant aggiuntoIl) {

        static DominioJson da(DominioAmmesso dominio) {
            return new DominioJson(dominio.host(), dominio.aggiuntoIl());
        }
    }
}
