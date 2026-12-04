package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.PianoCategorie;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.StatoCorrezioniOpt;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie.Assegnazione;
import it.unina.picus.monitoraggio.interno.dominio.BozzaCategorie.VoceRichiesta;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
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
    CorrezioniJson leggiCorrezioni(IdentitaAutenticata attore) {
        return CorrezioniJson.da(configurazione.leggiConfigurazioneCorrezioni(attore));
    }

    @PutMapping(value = "/configurazione-opt", consumes = MediaType.APPLICATION_JSON_VALUE)
    CorrezioniJson aggiornaCorrezioni(@RequestBody Map<String, Object> corpo, IdentitaAutenticata attore) {
        if (corpo == null || !(corpo.get("correzioniAbilitate") instanceof Boolean abilitate)) {
            throw new DatiConteggiNonValidiException(
                "Indica se le correzioni sono abilitate.",
                Map.of("correzioniAbilitate", "Campo booleano obbligatorio."));
        }
        return CorrezioniJson.da(configurazione.aggiornaConfigurazioneCorrezioni(attore, abilitate,
            scadenza(corpo.get("scadenzaCorrezioni")),
            revisione(corpo.get("versioneRecord"), "Revisione delle regole non valida.")));
    }

    /**
     * Legge la revisione così come è arrivata nel JSON: assente, e allora la rifiuta il caso d'uso, oppure un intero.
     * Un numero con decimali o una stringa danno 400 invece di essere convertiti in un'altra revisione.
     */
    private static Long revisione(Object valore, String messaggio) {
        if (valore == null) {
            return null;
        }
        if (valore instanceof Integer || valore instanceof Long) {
            return ((Number) valore).longValue();
        }
        throw new DatiConteggiNonValidiException(
            messaggio,
            Map.of("versioneRecord", "Indica una revisione non negativa."));
    }

    /** Legge la scadenza facoltativa delle correzioni: assente oppure un istante ISO-8601. */
    private static Instant scadenza(Object valore) {
        if (valore == null) {
            return null;
        }
        if (!(valore instanceof String testo) || testo.isBlank()) {
            throw new DatiConteggiNonValidiException(
                "Formato scadenza non valido.",
                Map.of("scadenzaCorrezioni", "Usa un timestamp ISO-8601 valido oppure null."));
        }
        try {
            return Instant.parse(testo.trim());
        } catch (DateTimeParseException ex) {
            throw new DatiConteggiNonValidiException(
                "Formato scadenza non valido.",
                Map.of("scadenzaCorrezioni", "Usa un timestamp ISO-8601 valido."));
        }
    }

    @GetMapping("/tracciati/{tracciato}/configurazioni")
    PianoJson leggiPianoCategorie(@PathVariable String tracciato, IdentitaAutenticata attore) {
        return PianoJson.da(configurazione.leggiPianoCategorie(attore, TracciatoMonitoraggio.daCodice(tracciato)));
    }

    @GetMapping("/tracciati/{tracciato}/versioni")
    List<VersioneJson> elencaVersioni(@PathVariable String tracciato, IdentitaAutenticata attore) {
        return configurazione.elencaVersioni(attore, TracciatoMonitoraggio.daCodice(tracciato)).stream()
                .map(VersioneJson::da)
                .toList();
    }

    @GetMapping("/tracciati/{tracciato}/versioni/{versioneId}")
    VersioneJson trovaVersione(@PathVariable String tracciato, @PathVariable UUID versioneId,
            IdentitaAutenticata attore) {
        return VersioneJson.da(
                configurazione.trovaVersione(attore, TracciatoMonitoraggio.daCodice(tracciato), versioneId));
    }

    @PostMapping(value = "/tracciati/{tracciato}/bozze", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<VersioneJson> creaBozza(
        @PathVariable String tracciato,
        @RequestBody BozzaJson corpo,
        IdentitaAutenticata attore) {
        TracciatoMonitoraggio t = TracciatoMonitoraggio.daCodice(tracciato);
        VersioneCategorie creata = configurazione.creaBozza(
            attore, t, corpo.codiceVersione(), corpo.descrizione(), VoceBozzaJson.richieste(corpo.voci()));
        return ResponseEntity.status(HttpStatus.CREATED).body(VersioneJson.da(creata));
    }

    @PutMapping(value = "/tracciati/{tracciato}/bozze/{versioneId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    VersioneJson aggiornaBozza(
        @PathVariable String tracciato,
        @PathVariable UUID versioneId,
        @RequestBody AggiornaBozzaJson corpo,
        IdentitaAutenticata attore) {
        TracciatoMonitoraggio t = TracciatoMonitoraggio.daCodice(tracciato);
        Long versioneAttesa = revisione(corpo.versioneRecord(), "Revisione della bozza non valida.");
        return VersioneJson.da(configurazione.aggiornaBozza(attore, t, versioneId, versioneAttesa,
            corpo.descrizione(), VoceBozzaJson.richieste(corpo.voci())));
    }

    @PostMapping(value = "/tracciati/{tracciato}/versioni/{versioneId}/pubblica", consumes = MediaType.APPLICATION_JSON_VALUE)
    VersioneJson pubblicaVersione(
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
        Trimestre trimestre = PeriodoRendicontazione.leggi(corpo.anno(), corpo.trimestre());
        Long versioneAttesa = revisione(corpo.versioneRecord(), "Revisione della versione non valida.");
        return VersioneJson.da(
                configurazione.pubblicaVersione(attore, t, versioneId, trimestre, versioneAttesa));
    }

    record VoceBozzaJson(String codice, String descrizione, String definizione, Integer ordine) {

        /** Le voci come le riceve il caso d'uso; una voce {@code null} resta tale e viene segnalata con la riga. */
        static List<VoceRichiesta> richieste(List<VoceBozzaJson> voci) {
            return voci == null ? null : voci.stream()
                    .map(v -> v == null ? null : new VoceRichiesta(v.codice(), v.descrizione(), v.definizione(),
                            v.ordine()))
                    .toList();
        }
    }

    record BozzaJson(String codiceVersione, String descrizione, List<VoceBozzaJson> voci) {}

    /** La revisione resta il valore JSON ricevuto: un {@code Long} accetterebbe 1.5 troncandolo a 1. */
    record AggiornaBozzaJson(Object versioneRecord, String descrizione, List<VoceBozzaJson> voci) {}

    /** La revisione resta il valore JSON ricevuto: un {@code Long} accetterebbe 1.5 troncandolo a 1. */
    record PubblicaVersioneJson(Integer anno, Integer trimestre, Object versioneRecord) {}

    /** Stato delle correzioni dei conteggi OPT, con la revisione da rimandare al salvataggio. */
    record CorrezioniJson(boolean correzioniAbilitate, Instant scadenzaCorrezioni, long versioneRecord) {

        static CorrezioniJson da(StatoCorrezioniOpt stato) {
            return new CorrezioniJson(stato.correzioniAbilitate(), stato.scadenzaCorrezioni(), stato.versioneRecord());
        }
    }

    /** Trimestri configurati di un tracciato e periodi che hanno già invii. */
    record PianoJson(List<AssegnazioneJson> assegnazioni, List<Trimestre> periodiConInvii) {

        static PianoJson da(PianoCategorie piano) {
            return new PianoJson(piano.assegnazioni().stream().map(AssegnazioneJson::da).toList(),
                    piano.periodiConInvii());
        }
    }

    /** Versione associata a un trimestre. */
    record AssegnazioneJson(Trimestre periodo, UUID versioneId, String codiceVersione, String descrizione,
                            String stato) {

        static AssegnazioneJson da(Assegnazione assegnazione) {
            return new AssegnazioneJson(assegnazione.periodo(), assegnazione.versioneId(),
                    assegnazione.codiceVersione(), assegnazione.descrizione(), assegnazione.stato().name());
        }
    }

    /** Versione delle categorie; il tracciato resta il nome dell'enum, come nel contratto in uso. */
    record VersioneJson(UUID id, String tracciato, String codiceVersione, String stato, String descrizione,
                        Instant creataIl, Instant pubblicataIl, long versioneRecord, List<VoceCategoriaJson> voci) {

        static VersioneJson da(VersioneCategorie versione) {
            return new VersioneJson(versione.id(), versione.tracciato().name(), versione.codiceVersione(),
                    versione.stato().name(), versione.descrizione(), versione.creataIl(), versione.pubblicataIl(),
                    versione.versioneRecord(), VoceCategoriaJson.di(versione.voci()));
        }
    }
}
