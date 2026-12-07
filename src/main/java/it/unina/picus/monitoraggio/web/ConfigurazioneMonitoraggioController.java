package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.PianoCategorie;
import it.unina.picus.monitoraggio.interno.applicazione.ConfigurazioneOptService.StatoCorrezioniOpt;
import it.unina.picus.monitoraggio.interno.applicazione.RettificheSchedeService;
import it.unina.picus.monitoraggio.interno.applicazione.StatoRegoleRettifica;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie.Assegnazione;
import it.unina.picus.monitoraggio.interno.dominio.BozzaCategorie.VoceRichiesta;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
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
 * Endpoint HTTP riservati al Banco per la configurazione del monitoraggio (#172, #246, #41, #415):
 * - abilitazione e scadenza delle correzioni dei conteggi OPT e delle rettifiche delle schede degli operatori;
 * - ciclo di bozze e pubblicazione per trimestre delle categorie di tracciato (TM-OPT-01 e TM-OP-01).
 */
@RestController
@RequestMapping(value = "/api/monitoraggio", produces = MediaType.APPLICATION_JSON_VALUE)
class ConfigurazioneMonitoraggioController {

    /** Messaggi per i valori del tipo sbagliato nei corpi della configurazione. */
    private static final String TESTO = "Indica un testo.";
    private static final String REVISIONE = "Indica una revisione non negativa.";
    private static final String VOCI = "Indica le categorie come elenco.";

    private final ConfigurazioneOptService configurazione;
    private final RettificheSchedeService rettificheSchede;

    ConfigurazioneMonitoraggioController(ConfigurazioneOptService configurazione,
            RettificheSchedeService rettificheSchede) {
        this.configurazione = configurazione;
        this.rettificheSchede = rettificheSchede;
    }

    @GetMapping("/configurazione-opt")
    CorrezioniJson leggiCorrezioni(IdentitaAutenticata attore) {
        return CorrezioniJson.da(configurazione.leggiConfigurazioneCorrezioni(attore));
    }

    @PutMapping(value = "/configurazione-opt", consumes = MediaType.APPLICATION_JSON_VALUE)
    CorrezioniJson aggiornaCorrezioni(@RequestBody RegoleCorrezioniJson corpo, IdentitaAutenticata attore) {
        return CorrezioniJson.da(configurazione.aggiornaConfigurazioneCorrezioni(attore, corpo.abilitate(),
            corpo.istanteScadenza(), corpo.versioneRecord()));
    }

    /** Regole delle rettifiche delle schede degli operatori (#415), con la stessa forma di quelle sui conteggi. */
    @GetMapping("/configurazione-schede")
    CorrezioniJson leggiRettificheSchede(IdentitaAutenticata attore) {
        return CorrezioniJson.da(rettificheSchede.leggiRegole(attore));
    }

    @PutMapping(value = "/configurazione-schede", consumes = MediaType.APPLICATION_JSON_VALUE)
    CorrezioniJson aggiornaRettificheSchede(@RequestBody RegoleCorrezioniJson corpo, IdentitaAutenticata attore) {
        return CorrezioniJson.da(rettificheSchede.aggiornaRegole(attore, corpo.abilitate(), corpo.istanteScadenza(),
            corpo.versioneRecord()));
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
        return VersioneJson.da(configurazione.aggiornaBozza(attore, t, versioneId, corpo.versioneRecord(),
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
        return VersioneJson.da(
                configurazione.pubblicaVersione(attore, t, versioneId, trimestre, corpo.versioneRecord()));
    }

    /**
     * Regole di una finestra di rettifica, per i conteggi OPT o per le schede. La revisione è un intero: un numero con
     * decimali o un testo danno 400 invece di essere convertiti in un'altra revisione.
     *
     * @param correzioniAbilitate correzioni ammesse
     * @param scadenzaCorrezioni data e ora ISO-8601 (senza fuso, ora di Roma) oltre cui non si corregge; {@code null} se non c'è
     * @param versioneRecord revisione da cui partono i valori; se manca la rifiuta il caso d'uso
     */
    @JsonRigoroso(campo = "regole", messaggio = "Usa solo i campi correzioniAbilitate, scadenzaCorrezioni e versioneRecord.")
    record RegoleCorrezioniJson(
            @FormatoJson(RegoleCorrezioniJson.BOOLEANO) Boolean correzioniAbilitate,
            @FormatoJson(RegoleCorrezioniJson.SCADENZA) String scadenzaCorrezioni,
            @FormatoJson(REVISIONE) Long versioneRecord) {

        static final String BOOLEANO = "Campo booleano obbligatorio.";
        static final String SCADENZA = "Usa un timestamp ISO-8601 valido oppure null.";
        private static final String SCADENZA_NON_VALIDA = "Formato scadenza non valido.";

        /**
         * @return se le correzioni sono abilitate
         * @throws DatiConteggiNonValidiException se il campo manca
         */
        boolean abilitate() {
            if (correzioniAbilitate == null) {
                throw new DatiConteggiNonValidiException(
                    "Indica se le correzioni sono abilitate.", Map.of("correzioniAbilitate", BOOLEANO));
            }
            return correzioniAbilitate;
        }

        /**
         * @return la scadenza facoltativa: assente oppure data e ora ISO-8601, senza fuso in ora di Roma
         * @throws DatiConteggiNonValidiException se il testo è vuoto o non indica un istante esistente
         */
        Instant istanteScadenza() {
            if (scadenzaCorrezioni == null) {
                return null;
            }
            if (scadenzaCorrezioni.isBlank()) {
                throw new DatiConteggiNonValidiException(SCADENZA_NON_VALIDA, Map.of("scadenzaCorrezioni", SCADENZA));
            }
            try {
                return OraDiRoma.leggi(scadenzaCorrezioni);
            } catch (DateTimeParseException ex) {
                throw new DatiConteggiNonValidiException(SCADENZA_NON_VALIDA,
                    Map.of("scadenzaCorrezioni", "Usa una data e un orario esistenti, in ora di Roma."));
            }
        }
    }

    /**
     * Categoria di una bozza.
     *
     * @param codice codice della categoria
     * @param descrizione descrizione breve
     * @param definizione regola di conteggio
     * @param ordine posizione nel modulo
     */
    @JsonRigoroso(messaggio = "Indica soltanto codice, descrizione, definizione e ordine della categoria.")
    record VoceBozzaJson(@FormatoJson(TESTO) String codice, @FormatoJson(TESTO) String descrizione,
            @FormatoJson(TESTO) String definizione,
            @FormatoJson("Indica l'ordine come numero intero.") Integer ordine) {

        /** Le voci come le riceve il caso d'uso; una voce {@code null} resta tale e viene segnalata con la riga. */
        static List<VoceRichiesta> richieste(List<VoceBozzaJson> voci) {
            return voci == null ? null : voci.stream()
                    .map(v -> v == null ? null : new VoceRichiesta(v.codice(), v.descrizione(), v.definizione(),
                            v.ordine()))
                    .toList();
        }
    }

    /**
     * Nuova bozza. Una categoria {@code null} arriva al caso d'uso, che la segnala con la riga insieme agli altri errori.
     *
     * @param codiceVersione codice della versione
     * @param descrizione descrizione della versione
     * @param voci categorie
     */
    @JsonRigoroso(campo = "bozza", messaggio = "Usa solo i campi codiceVersione, descrizione e voci.")
    record BozzaJson(@FormatoJson(TESTO) String codiceVersione, @FormatoJson(TESTO) String descrizione,
            @FormatoJson(VOCI) @JsonSetter(contentNulls = Nulls.SET) List<VoceBozzaJson> voci) {}

    /**
     * Modifica di una bozza, con la revisione da cui parte.
     *
     * @param versioneRecord revisione della bozza letta
     * @param descrizione descrizione della versione
     * @param voci categorie; una {@code null} è segnalata con la riga dal caso d'uso
     */
    @JsonRigoroso(campo = "bozza", messaggio = "Usa solo i campi versioneRecord, descrizione e voci.")
    record AggiornaBozzaJson(@FormatoJson(REVISIONE) Long versioneRecord, @FormatoJson(TESTO) String descrizione,
            @FormatoJson(VOCI) @JsonSetter(contentNulls = Nulls.SET) List<VoceBozzaJson> voci) {}

    /**
     * Pubblicazione di una versione per un trimestre, con la revisione da cui parte.
     *
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre
     * @param versioneRecord revisione della versione letta
     */
    @JsonRigoroso(campo = "trimestre", messaggio = "Usa solo i campi anno, trimestre e versioneRecord.")
    record PubblicaVersioneJson(@FormatoJson("L'anno deve essere un numero intero.") Integer anno,
            @FormatoJson("Il trimestre deve essere un numero intero tra 1 e 4.") Integer trimestre,
            @FormatoJson(REVISIONE) Long versioneRecord) {}

    /** Stato di una finestra di rettifica, con la revisione da rimandare al salvataggio. */
    record CorrezioniJson(boolean correzioniAbilitate, Instant scadenzaCorrezioni, long versioneRecord) {

        static CorrezioniJson da(StatoCorrezioniOpt stato) {
            return new CorrezioniJson(stato.correzioniAbilitate(), stato.scadenzaCorrezioni(), stato.versioneRecord());
        }

        static CorrezioniJson da(StatoRegoleRettifica stato) {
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
