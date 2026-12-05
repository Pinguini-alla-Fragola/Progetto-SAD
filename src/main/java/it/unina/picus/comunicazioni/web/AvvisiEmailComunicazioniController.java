package it.unina.picus.comunicazioni.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni.AvvisoEmail;
import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni.RipetizioneAvvisiEmail;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

/**
 * Avvisi email di una comunicazione inviata, per il solo Banco (#261): lo stato di ogni destinatario e la ripetizione
 * di quelli non riusciti. Notifica in app e riscontri hanno le loro rotte e non cambiano.
 */
@RestController
@Profile("!skeleton")
@RequestMapping(value = "/api/comunicazioni/{comunicazioneId}/avvisi-email",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class AvvisiEmailComunicazioniController {

    /**
     * Avviso email di un destinatario.
     *
     * @param destinatarioId account destinatario
     * @param nomeVisualizzato nome dell'organizzazione o dell'operatore
     * @param stato {@code IN_CODA}, {@code INVIATO}, {@code SIMULATO}, {@code NON_RIUSCITO} o
     *              {@code DESTINATARIO_NON_ATTIVO}
     * @param tentativi tentativi automatici fatti nel giro corrente
     * @param aggiornatoIl istante dell'ultimo cambiamento
     */
    public record AvvisoEmailJson(UUID destinatarioId, String nomeVisualizzato, String stato, int tentativi,
            Instant aggiornatoIl) {

        static AvvisoEmailJson da(AvvisoEmail avviso) {
            return new AvvisoEmailJson(avviso.destinatarioId(), avviso.nomeVisualizzato(), avviso.stato().name(),
                    avviso.tentativi(), avviso.aggiornatoIl());
        }

        static List<AvvisoEmailJson> da(List<AvvisoEmail> avvisi) {
            return avvisi.stream().map(AvvisoEmailJson::da).toList();
        }
    }

    /**
     * Esito della ripetizione.
     *
     * @param rimessiInCoda avvisi non riusciti tornati in coda, zero se non ce n'erano
     * @param avvisi stato aggiornato di tutti gli avvisi
     */
    public record RipetizioneJson(int rimessiInCoda, List<AvvisoEmailJson> avvisi) {

        static RipetizioneJson da(RipetizioneAvvisiEmail ripetizione) {
            return new RipetizioneJson(ripetizione.rimessiInCoda(), AvvisoEmailJson.da(ripetizione.avvisi()));
        }
    }

    private final AvvisiEmailComunicazioni avvisi;

    public AvvisiEmailComunicazioniController(AvvisiEmailComunicazioni avvisi) {
        this.avvisi = avvisi;
    }

    /** Stato dell'avviso email di ogni destinatario, in ordine di nome come i riscontri. */
    @GetMapping
    public List<AvvisoEmailJson> elenco(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId) {
        return AvvisoEmailJson.da(avvisi.elenco(attore, comunicazioneId));
    }

    /** Rimette in coda gli avvisi non riusciti; ripetuta, non spedisce email in più. */
    @PostMapping("/ripetizione")
    public RipetizioneJson ripeti(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId) {
        return RipetizioneJson.da(avvisi.ripeti(attore, comunicazioneId));
    }
}
