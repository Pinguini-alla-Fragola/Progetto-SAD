package it.unina.picus.comunicazioni.web;

import it.unina.picus.comunicazioni.interno.applicazione.ConfermaConPulsanteException;
import it.unina.picus.comunicazioni.interno.applicazione.ServizioConfermaRicezione;
import it.unina.picus.comunicazioni.interno.dominio.OrigineConferma;
import it.unina.picus.comunicazioni.interno.dominio.RiscontroLettura;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Espone il comando di conferma di ricezione per il destinatario in sessione. */
@RestController
public class ConfermaRicezioneController {

    private final ServizioConfermaRicezione servizio;

    /**
     * Collega la rotta di conferma al relativo caso d'uso.
     *
     * @param servizio servizio applicativo di conferma
     */
    public ConfermaRicezioneController(ServizioConfermaRicezione servizio) {
        this.servizio = servizio;
    }

    /**
     * Registra il riscontro del destinatario in sessione. Il corpo della richiesta non conta: si conferma sempre e
     * solo per l'account della sessione.
     *
     * @param attore identità ricavata dal resolver della sessione
     * @param comunicazioneId identificativo della comunicazione indicato nella rotta
     * @param origine {@code APERTURA} se la chiede la pagina appena aperta, {@code PULSANTE} (predefinita) se chi
     *                legge ha premuto «Confermo la lettura»
     * @return istante della prima conferma per l'account in sessione e modo in cui è arrivata
     */
    @PostMapping("/api/comunicazioni/{comunicazioneId}/ricezione")
    public ConfermaLetturaJson confermaRicezione(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId,
            @RequestParam(defaultValue = "PULSANTE") OrigineConferma origine) {
        return ConfermaLetturaJson.da(servizio.confermaRicezione(attore, comunicazioneId, origine));
    }

    /** La pagina aperta voleva confermare da sola, ma il Banco ora chiede il pulsante: niente riscontro. */
    @ExceptionHandler(ConfermaConPulsanteException.class)
    ResponseEntity<ErroreApi> confermaConPulsante() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErroreApi(ConfermaConPulsanteException.CODICE,
                ConfermaConPulsanteException.MESSAGGIO, Map.of()));
    }

    /**
     * Riscontro registrato, come lo legge la pagina della comunicazione.
     *
     * @param confermataIl istante della prima conferma
     * @param confermataAllApertura {@code true} se la conferma è arrivata all'apertura, {@code false} se con il
     *                              pulsante
     */
    public record ConfermaLetturaJson(Instant confermataIl, boolean confermataAllApertura) {

        static ConfermaLetturaJson da(RiscontroLettura riscontro) {
            return new ConfermaLetturaJson(riscontro.confermataIl(), riscontro.allApertura());
        }
    }
}
