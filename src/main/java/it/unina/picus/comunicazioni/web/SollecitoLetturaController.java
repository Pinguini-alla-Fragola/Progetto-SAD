package it.unina.picus.comunicazioni.web;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.interno.applicazione.SollecitoLettura;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Promemoria del Banco a chi non ha ancora confermato la lettura di una comunicazione: senza corpo a tutti, con
 * l'elenco degli account solo a quelli, per esempio i destinatari di un comune.
 */
@RestController
class SollecitoLetturaController {

    /**
     * Account a cui mandare il promemoria, scelti con i filtri della pagina.
     *
     * @param destinatari identificativi degli account; se manca, il promemoria va a tutti
     */
    @JsonRigoroso(campo = SollecitoLettura.CAMPO_DESTINATARI, messaggio = SollecitoJsonRichiesta.MESSAGGIO)
    record SollecitoJsonRichiesta(@FormatoJson(SollecitoJsonRichiesta.MESSAGGIO) List<String> destinatari) {

        static final String MESSAGGIO = "Indica gli account a cui mandare il promemoria";
    }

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
    SollecitoJson sollecita(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId,
            @RequestBody(required = false) SollecitoJsonRichiesta corpo) {
        List<String> destinatari = corpo == null ? null : corpo.destinatari();
        return new SollecitoJson(sollecito.sollecita(attore, comunicazioneId, destinatari));
    }
}
