package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.PianoCategorie;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.StatoCorrezioniOpt;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore;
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

import java.text.Normalizer;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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

    private static final int MAX_DESCRIZIONE = 255;
    private static final int MAX_DEFINIZIONE = 1000;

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

    @GetMapping("/tracciati/{tracciato}/configurazioni")
    PianoCategorie leggiPianoCategorie(@PathVariable String tracciato, IdentitaAutenticata attore) {
        return configurazione.leggiPianoCategorie(attore, TracciatoMonitoraggio.daCodice(tracciato));
    }

    @GetMapping("/tracciati/{tracciato}/versioni")
    List<VersioneCategorie> elencaVersioni(@PathVariable String tracciato, IdentitaAutenticata attore) {
        return configurazione.elencaVersioni(attore, TracciatoMonitoraggio.daCodice(tracciato));
    }

    @GetMapping("/tracciati/{tracciato}/versioni/{versioneId}")
    VersioneCategorie trovaVersione(@PathVariable String tracciato, @PathVariable UUID versioneId,
            IdentitaAutenticata attore) {
        return configurazione.trovaVersione(attore, TracciatoMonitoraggio.daCodice(tracciato), versioneId);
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
            attore, t, versioneId, corpo.versioneRecord(), corpo.descrizione(), mappaVoci(corpo.voci()));
    }

    @PostMapping(value = "/tracciati/{tracciato}/versioni/{versioneId}/pubblica", consumes = MediaType.APPLICATION_JSON_VALUE)
    VersioneCategorie pubblicaVersione(
        @PathVariable String tracciato,
        @PathVariable UUID versioneId,
        @RequestBody(required = false) PubblicaVersioneJson corpo,
        IdentitaAutenticata attore) {
        TracciatoMonitoraggio t = TracciatoMonitoraggio.daCodice(tracciato);
        if (corpo == null || corpo.anno() == null || corpo.trimestre() == null) {
            throw new DatiConteggiNonValidiException(
                "Indica sia anno sia trimestre di destinazione.",
                Map.of("trimestre", "Anno e trimestre sono obbligatori per la pubblicazione."));
        }
        if (corpo.trimestre() < 1 || corpo.trimestre() > 4) {
            throw new DatiConteggiNonValidiException(
                "Trimestre di destinazione non valido.",
                Map.of("trimestre", "Il trimestre deve essere compreso tra 1 e 4."));
        }
        if (corpo.anno() < 1) {
            throw new DatiConteggiNonValidiException(
                "Anno di destinazione non valido.", Map.of("anno", "Indica un anno valido."));
        }
        Trimestre trimestre = new Trimestre(corpo.anno(), corpo.trimestre());
        return configurazione.pubblicaVersione(attore, t, versioneId, trimestre, corpo.versioneRecord());
    }

    private static List<VoceCategoriaVersione> mappaVoci(List<VoceBozzaJson> vociJson) {
        if (vociJson == null) {
            return List.of();
        }
        Map<String, String> errori = new LinkedHashMap<>();
        for (int i = 0; i < vociJson.size(); i++) {
            validaVoce(vociJson.get(i), "voci[" + i + "]", errori);
        }
        if (!errori.isEmpty()) {
            throw new DatiConteggiNonValidiException("Dati della versione categorie non validi.", errori);
        }
        Set<String> codiciUsati = new HashSet<>();
        for (VoceBozzaJson voce : vociJson) {
            if (voce.codice() != null && !voce.codice().isBlank()) codiciUsati.add(voce.codice());
        }
        List<VoceCategoriaVersione> risultato = new ArrayList<>(vociJson.size());
        for (int i = 0; i < vociJson.size(); i++) {
            VoceBozzaJson v = vociJson.get(i);
            String definizione = (v.definizione() == null || v.definizione().trim().isBlank())
                ? v.descrizione()
                : v.definizione();
            int ordine = v.ordine() != null ? v.ordine() : i;
            String codice = v.codice() == null || v.codice().isBlank()
                    ? generaCodiceCategoria(v.descrizione(), codiciUsati)
                    : v.codice();
            risultato.add(new VoceCategoriaVersione(codice, v.descrizione(), definizione, ordine));
        }
        return List.copyOf(risultato);
    }

    private static String generaCodiceCategoria(String nome, Set<String> codiciUsati) {
        String base = Normalizer.normalize(nome, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("(^_)|(_$)", "");
        if (base.isEmpty()) base = "CATEGORIA";
        if (base.length() > 48) base = base.substring(0, 48);
        String candidato;
        do {
            // Una categoria nuova non deve riusare per errore il codice di una voce storica.
            candidato = base + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        } while (!codiciUsati.add(candidato));
        return candidato;
    }

    /** Controlla la voce prima di costruire il record, così ogni errore indica la riga e il campo da correggere. */
    private static void validaVoce(VoceBozzaJson v, String prefisso, Map<String, String> errori) {
        if (v == null) {
            errori.put(prefisso, "Oggetto categoria obbligatorio.");
            return;
        }
        if (v.codice() != null && !v.codice().isBlank() && !TracciatoSchedaOperatore.codiceCategoriaValido(v.codice())) {
            errori.put(prefisso + ".codice", "Codice categoria non valido.");
        }
        if (v.descrizione() == null || v.descrizione().trim().isEmpty() || v.descrizione().trim().length() > MAX_DESCRIZIONE) {
            errori.put(prefisso + ".descrizione", "Descrizione della categoria obbligatoria (max 255 caratteri).");
        }
        if (v.definizione() != null && !v.definizione().trim().isBlank()
                && v.definizione().trim().length() > MAX_DEFINIZIONE) {
            errori.put(prefisso + ".definizione", "Definizione operativa troppo lunga (max 1000 caratteri).");
        }
        if (v.ordine() != null && v.ordine() < 0) {
            errori.put(prefisso + ".ordine", "Ordine della categoria non negativo richiesto.");
        }
    }

    record VoceBozzaJson(String codice, String descrizione, String definizione, Integer ordine) {}

    record BozzaJson(String codiceVersione, String descrizione, List<VoceBozzaJson> voci) {}

    record AggiornaBozzaJson(Long versioneRecord, String descrizione, List<VoceBozzaJson> voci) {}

    record PubblicaVersioneJson(Integer anno, Integer trimestre, Long versioneRecord) {}
}
