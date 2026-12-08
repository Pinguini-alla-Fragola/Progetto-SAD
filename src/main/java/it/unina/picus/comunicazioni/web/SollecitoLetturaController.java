package it.unina.picus.comunicazioni.web;

import java.util.UUID;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.interno.applicazione.SollecitoLettura;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Promemoria del Banco a chi non ha ancora confermato la lettura di una comunicazione. */
@RestController
class SollecitoLetturaController {

    /**
     * Esito del promemoria.
     *
     * @param sollecitati destinatari che lo ricevono, zero se hanno già confermato tutti
     */
    record SollecitoJson(int sollecitati) {}

    private final SollecitoLettura sollecito;

    SollecitoLetturaController(SollecitoLettura sollecito) {
        this.sollecito = sollecito;
    }

    @PostMapping("/api/comunicazioni/{comunicazioneId}/sollecito")
    SollecitoJson sollecita(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId) {
        return new SollecitoJson(sollecito.sollecita(attore, comunicazioneId));
    }
}
