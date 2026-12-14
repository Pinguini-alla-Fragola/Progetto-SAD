package it.unina.picus.monitoraggio.web;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.monitoraggio.interno.applicazione.RegoleRettificheService;
import it.unina.picus.monitoraggio.interno.applicazione.StatoRegoleRettifica;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Regole delle rettifiche, riservate al Banco (#415): se le schede già inviate si possono rettificare e fino a quando,
 * una finestra per le schede delle OPT e una per quelle degli operatori.
 */
@RestController
@ConditionalOnProperty(name = "picus.rendicontazione.remota", havingValue = "false", matchIfMissing = true)
@RequestMapping(value = "/api/monitoraggio", produces = MediaType.APPLICATION_JSON_VALUE)
class ConfigurazioneMonitoraggioController {

    private static final String REVISIONE = RegoleRettificheService.REVISIONE_NON_NEGATIVA;

    private final RegoleRettificheService regole;

    ConfigurazioneMonitoraggioController(RegoleRettificheService regole) {
        this.regole = regole;
    }

    @GetMapping("/configurazione-opt")
    CorrezioniJson leggiCorrezioni(IdentitaAutenticata attore) {
        return CorrezioniJson.da(regole.leggi(attore, TipoScheda.OPT));
    }

    @PutMapping(value = "/configurazione-opt", consumes = MediaType.APPLICATION_JSON_VALUE)
    CorrezioniJson aggiornaCorrezioni(@RequestBody RegoleCorrezioniJson corpo, IdentitaAutenticata attore) {
        return CorrezioniJson.da(regole.aggiorna(attore, TipoScheda.OPT, corpo.abilitate(), corpo.istanteScadenza(),
                corpo.versioneRecord()));
    }

    @GetMapping("/configurazione-schede")
    CorrezioniJson leggiRettificheSchede(IdentitaAutenticata attore) {
        return CorrezioniJson.da(regole.leggi(attore, TipoScheda.OPERATORE));
    }

    @PutMapping(value = "/configurazione-schede", consumes = MediaType.APPLICATION_JSON_VALUE)
    CorrezioniJson aggiornaRettificheSchede(@RequestBody RegoleCorrezioniJson corpo, IdentitaAutenticata attore) {
        return CorrezioniJson.da(regole.aggiorna(attore, TipoScheda.OPERATORE, corpo.abilitate(),
                corpo.istanteScadenza(), corpo.versioneRecord()));
    }

    /**
     * Regole di una finestra di rettifica, per le schede delle OPT o degli operatori. La revisione è un intero: un
     * numero con decimali o un testo danno 400 invece di essere convertiti in un'altra revisione.
     *
     * @param correzioniAbilitate correzioni ammesse
     * @param scadenzaCorrezioni data e ora ISO-8601 (senza fuso, ora di Roma) oltre cui non si corregge; {@code null}
     *        se non c'è
     * @param versioneRecord revisione da cui partono i valori; se manca la rifiuta il caso d'uso
     */
    @JsonRigoroso(campo = "regole",
            messaggio = "Usa solo i campi correzioniAbilitate, scadenzaCorrezioni e versioneRecord.")
    record RegoleCorrezioniJson(
            @FormatoJson(RegoleCorrezioniJson.BOOLEANO) Boolean correzioniAbilitate,
            @FormatoJson(RegoleCorrezioniJson.SCADENZA) String scadenzaCorrezioni,
            @FormatoJson(REVISIONE) Long versioneRecord) {

        static final String BOOLEANO = "Campo booleano obbligatorio.";
        static final String SCADENZA = "Usa un timestamp ISO-8601 valido oppure null.";
        private static final String SCADENZA_NON_VALIDA = "Formato scadenza non valido.";

        /**
         * @return se le correzioni sono abilitate
         * @throws DatiSchedaNonValidiException se il campo manca
         */
        boolean abilitate() {
            if (correzioniAbilitate == null) {
                throw new DatiSchedaNonValidiException(
                    "Indica se le correzioni sono abilitate.", Map.of("correzioniAbilitate", BOOLEANO));
            }
            return correzioniAbilitate;
        }

        /**
         * @return la scadenza facoltativa: assente oppure data e ora ISO-8601, senza fuso in ora di Roma
         * @throws DatiSchedaNonValidiException se il testo è vuoto o non indica un istante esistente
         */
        Instant istanteScadenza() {
            if (scadenzaCorrezioni == null) {
                return null;
            }
            if (scadenzaCorrezioni.isBlank()) {
                throw new DatiSchedaNonValidiException(SCADENZA_NON_VALIDA, Map.of("scadenzaCorrezioni", SCADENZA));
            }
            try {
                return OraDiRoma.leggi(scadenzaCorrezioni);
            } catch (DateTimeParseException ex) {
                throw new DatiSchedaNonValidiException(SCADENZA_NON_VALIDA,
                    Map.of("scadenzaCorrezioni", "Usa una data e un orario esistenti."));
            }
        }
    }

    /** Stato di una finestra di rettifica, con la revisione da rimandare al salvataggio. */
    record CorrezioniJson(boolean correzioniAbilitate, Instant scadenzaCorrezioni, long versioneRecord) {

        static CorrezioniJson da(StatoRegoleRettifica stato) {
            return new CorrezioniJson(stato.correzioniAbilitate(), stato.scadenzaCorrezioni(), stato.versioneRecord());
        }
    }
}
