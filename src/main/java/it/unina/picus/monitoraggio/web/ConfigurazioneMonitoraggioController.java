package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.StatoCorrezioniOpt;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Endpoint HTTP riservati al Banco per la configurazione del monitoraggio (#172, #246, #41):
 * - abilitazione e scadenza delle correzioni dei conteggi OPT;
 * - ciclo di bozze e pubblicazione per trimestre delle categorie di tracciato (TM-OPT-01 e TM-OP-01).
 */
@RestController
@Profile("!skeleton")
@RequestMapping(value = "/api/monitoraggio", produces = MediaType.APPLICATION_JSON_VALUE)
class ConfigurazioneMonitoraggioController {

    private final ConfigurazioneOptService configurazione;

    ConfigurazioneMonitoraggioController(ConfigurazioneOptService configurazione) {
        this.configurazione = configurazione;
    }

    @GetMapping("/configurazione-opt")
    StatoCorrezioniOpt leggiCorrezioni(IdentitaAutenticata attore) {
        return configurazione.leggiConfigurazioneCorrezioni(attore);
    }

    @PutMapping(value = "/configurazione-opt", consumes = MediaType.APPLICATION_JSON_VALUE)
    StatoCorrezioniOpt aggiornaCorrezioni(@RequestBody Map<String, Object> corpo, IdentitaAutenticata attore) {
        if (corpo == null || !(corpo.get("correzioniAbilitate") instanceof Boolean abilitate)) {
            throw new DatiConteggiNonValidiException(
                "Indica se le correzioni sono abilitate.",
                Map.of("correzioniAbilitate", "Campo booleano obbligatorio."));
        }
        Instant scadenza = null;
        Object scadenzaObj = corpo.get("scadenzaCorrezioni");
        if (scadenzaObj != null) {
            if (!(scadenzaObj instanceof String testo) || testo.isBlank()) {
                throw new DatiConteggiNonValidiException(
                    "Formato scadenza non valido.",
                    Map.of("scadenzaCorrezioni", "Usa un timestamp ISO-8601 valido oppure null."));
            }
            try {
                scadenza = Instant.parse(testo.trim());
            } catch (DateTimeParseException ex) {
                throw new DatiConteggiNonValidiException(
                    "Formato scadenza non valido.",
                    Map.of("scadenzaCorrezioni", "Usa un timestamp ISO-8601 valido."));
            }
        }
        return configurazione.aggiornaConfigurazioneCorrezioni(attore, abilitate, scadenza);
    }

    @GetMapping("/tracciati/{tracciato}/versioni")
    List<VersioneCategorie> elencaVersioni(@PathVariable String tracciato, IdentitaAutenticata attore) {
        return configurazione.elencaVersioni(attore, TracciatoMonitoraggio.daCodice(tracciato));
    }

    @PostMapping(value = "/tracciati/{tracciato}/bozze", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<VersioneCategorie> creaBozza(
        @PathVariable String tracciato,
        @RequestBody BozzaJson corpo,
        IdentitaAutenticata attore) {
        TracciatoMonitoraggio t = TracciatoMonitoraggio.daCodice(tracciato);
        if (corpo == null) {
            throw new DatiConteggiNonValidiException("Corpo della richiesta obbligatorio.", Map.of());
        }
        VersioneCategorie creata = configurazione.creaBozza(
            attore, t, corpo.codiceVersione(), corpo.descrizione(), mappaVoci(corpo.voci()));
        return ResponseEntity.status(HttpStatus.CREATED).body(creata);
    }

    @PutMapping(value = "/tracciati/{tracciato}/bozze/{versioneId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    VersioneCategorie aggiornaBozza(
        @PathVariable String tracciato,
        @PathVariable UUID versioneId,
        @RequestBody AggiornaBozzaJson corpo,
        IdentitaAutenticata attore) {
        TracciatoMonitoraggio t = TracciatoMonitoraggio.daCodice(tracciato);
        if (corpo == null) {
            throw new DatiConteggiNonValidiException("Corpo della richiesta obbligatorio.", Map.of());
        }
        return configurazione.aggiornaBozza(
            attore, t, versioneId, corpo.descrizione(), mappaVoci(corpo.voci()));
    }

    @PostMapping(value = "/tracciati/{tracciato}/versioni/{versioneId}/pubblica", consumes = MediaType.APPLICATION_JSON_VALUE)
    VersioneCategorie pubblicaVersione(
        @PathVariable String tracciato,
        @PathVariable UUID versioneId,
        @RequestBody(required = false) PubblicaVersioneJson corpo,
        IdentitaAutenticata attore) {
        TracciatoMonitoraggio t = TracciatoMonitoraggio.daCodice(tracciato);
        Trimestre trimestre = null;
        if (corpo != null && (corpo.anno() != null || corpo.trimestre() != null)) {
            if (corpo.anno() == null || corpo.trimestre() == null) {
                throw new DatiConteggiNonValidiException(
                    "Indica sia anno sia trimestre.",
                    Map.of("trimestre", "Anno e trimestre devono essere entrambi presenti."));
            }
            trimestre = new Trimestre(corpo.anno(), corpo.trimestre());
        }
        return configurazione.pubblicaVersione(attore, t, versioneId, trimestre);
    }

    private static List<VoceCategoriaVersione> mappaVoci(List<VoceBozzaJson> vociJson) {
        if (vociJson == null) {
            return List.of();
        }
        List<VoceCategoriaVersione> risultato = new ArrayList<>(vociJson.size());
        for (int i = 0; i < vociJson.size(); i++) {
            VoceBozzaJson v = vociJson.get(i);
            if (v == null) {
                throw new DatiConteggiNonValidiException(
                    "Categoria non valida.", Map.of("voci[" + i + "]", "Oggetto categoria obbligatorio."));
            }
            String definizione = (v.definizione() == null || v.definizione().isBlank())
                ? v.descrizione()
                : v.definizione();
            int ordine = v.ordine() != null ? v.ordine() : i;
            risultato.add(new VoceCategoriaVersione(v.codice(), v.descrizione(), definizione, ordine));
        }
        return List.copyOf(risultato);
    }

    record VoceBozzaJson(String codice, String descrizione, String definizione, Integer ordine) {}

    record BozzaJson(String codiceVersione, String descrizione, List<VoceBozzaJson> voci) {}

    record AggiornaBozzaJson(String descrizione, List<VoceBozzaJson> voci) {}

    record PubblicaVersioneJson(Integer anno, Integer trimestre) {}
}
