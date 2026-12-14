package it.unina.picus.monitoraggio.web;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.monitoraggio.interno.applicazione.PeriodiMonitoraggio;
import it.unina.picus.monitoraggio.interno.applicazione.RiepilogoTrimestri;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Periodi che il Banco può scegliere nel monitoraggio: gli anni con almeno una scheda ricevuta e i trimestri ammessi,
 * dal primo all'ultimo concluso secondo il server.
 */
@RestController
@ConditionalOnProperty(name = "picus.rendicontazione.remota", havingValue = "false", matchIfMissing = true)
class AnniMonitoraggioController {

    private final RiepilogoTrimestri riepiloghi;

    AnniMonitoraggioController(RiepilogoTrimestri riepiloghi) {
        this.riepiloghi = riepiloghi;
    }

    @GetMapping(value = "/api/monitoraggio/trimestri", produces = MediaType.APPLICATION_JSON_VALUE)
    AnniJson anni(IdentitaAutenticata attore) {
        PeriodiMonitoraggio periodi = riepiloghi.periodi(attore);
        return new AnniJson(periodi.anni(), periodi.primo(), periodi.ultimoConcluso());
    }

    /**
     * Anni con schede e trimestri ammessi.
     *
     * @param anni anni con almeno una scheda, dal più recente; vuoto se non ne è arrivata nessuna
     * @param primo primo trimestre che si può scegliere
     * @param ultimoConcluso trimestre concluso più recente, l'ultimo che si può scegliere
     */
    record AnniJson(List<Integer> anni, Trimestre primo, Trimestre ultimoConcluso) {}
}
