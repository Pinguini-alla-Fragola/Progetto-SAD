package it.unina.picus.monitoraggio.web;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.monitoraggio.interno.applicazione.RiepilogoTrimestri;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Anni che il Banco può scegliere nel monitoraggio: quelli con almeno una scheda ricevuta. */
@RestController
class AnniMonitoraggioController {

    private final RiepilogoTrimestri riepiloghi;

    AnniMonitoraggioController(RiepilogoTrimestri riepiloghi) {
        this.riepiloghi = riepiloghi;
    }

    @GetMapping(value = "/api/monitoraggio/trimestri", produces = MediaType.APPLICATION_JSON_VALUE)
    AnniJson anni(IdentitaAutenticata attore) {
        return new AnniJson(riepiloghi.anni(attore));
    }

    /**
     * Anni con schede.
     *
     * @param anni anni con almeno una scheda, dal più recente; vuoto se non ne è arrivata nessuna
     */
    record AnniJson(List<Integer> anni) {}
}
