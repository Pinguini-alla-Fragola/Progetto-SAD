package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaSintesi;
import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VersioneScheda;
import it.unina.picus.monitoraggio.interno.applicazione.RettificheSchedeService;
import it.unina.picus.monitoraggio.interno.applicazione.ServizioSchedeOperatore;
import it.unina.picus.monitoraggio.interno.applicazione.ServizioSchedeOperatore.ConfigurazioneModulo;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreAssenteException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.PeriodoRendicontazione;
import it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoSchedaOperatore.Campo;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.NomiAccountApi.Nominativo;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** API HTTP del primo invio, della consultazione e della rettifica della scheda personale TM-OP-01. */
@RestController
@RequestMapping(value = SchedeOperatoreController.PERCORSO, produces = MediaType.APPLICATION_JSON_VALUE)
class SchedeOperatoreController {

    static final String PERCORSO = "/api/monitoraggio/schede-operatore";
    /** Anno più alto accettato dal filtro dell'elenco: oltre non può esistere nessuna scheda. */
    private static final int ANNO_MASSIMO = 9999;
    private final ServizioSchedeOperatore schede;
    private final RettificheSchedeService rettifiche;
    private final LettoreSchedaJson lettore;
    private final NomiAccountApi nomiAccount;

    /** Collega gli endpoint ai casi d'uso, al lettore del tracciato JSON e ai nomi degli account. */
    SchedeOperatoreController(ServizioSchedeOperatore schede, RettificheSchedeService rettifiche,
            LettoreSchedaJson lettore, NomiAccountApi nomiAccount) {
        this.schede = schede;
        this.rettifiche = rettifiche;
        this.lettore = lettore;
        this.nomiAccount = nomiAccount;
    }

    /** Restituisce all'operatore i campi del modulo e la configurazione di categorie per il periodo scelto. */
    @GetMapping("/modulo")
    Modulo modulo(IdentitaAutenticata attore, @RequestParam(required = false) Integer anno,
                  @RequestParam(required = false) Integer trimestre) {
        Trimestre scelto = periodo(anno, trimestre);
        ConfigurazioneModulo configurazione = schede.moduloPer(attore, scelto);
        return new Modulo(scelto, TracciatoSchedaOperatore.CODICE, TracciatoSchedaOperatore.VERSIONE,
                TracciatoSchedaOperatore.campi().stream().map(CampoJson::da).toList(),
                ConfigurazioneModuloJson.da(configurazione));
    }

    /** Invia la scheda e conferma con HTTP 201, riferimento alla risorsa e periodo registrato. */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Ricevuta> invia(IdentitaAutenticata attore, @RequestParam(required = false) Integer anno,
                                   @RequestParam(required = false) Integer trimestre, InputStream corpo)
            throws IOException {
        Trimestre periodo = periodo(anno, trimestre);
        UUID id = schede.inviaSchedaOperatore(attore, periodo, lettore.leggi(corpo));
        return ResponseEntity.created(URI.create(PERCORSO + "/" + id)).body(new Ricevuta(id, periodo));
    }

    /**
     * Pagina delle schede personali inviate dall'operatore autenticato, dalla più recente, con gli anni da proporre
     * nel filtro. Ricerca e filtro per anno valgono su tutto l'elenco.
     */
    @GetMapping("/mie")
    PaginaSchedeOperatore mie(IdentitaAutenticata attore, @RequestParam(required = false) String testo,
                              @RequestParam(required = false) String anno,
                              @RequestParam(required = false) String pagina,
                              @RequestParam(required = false) String dimensione) {
        ParametriElenco parametri = new ParametriElenco();
        String cercato = parametri.testo(testo);
        Integer annoCercato = parametri.numero("anno", anno, ANNO_MASSIMO);
        Paginazione paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        Pagina<SchedaSintesi> elenco = schede.paginaSchedeOperatore(attore, annoCercato, cercato, paginazione);
        return new PaginaSchedeOperatore(elenco.elementi(), elenco.pagina(), elenco.dimensione(), elenco.totale(),
                schede.anniSchedeOperatore(attore));
    }

    /**
     * Pagina per il Banco delle schede ricevute nel periodo selezionato, in ordine di invio, con i nominativi dei
     * soli operatori della pagina: la vista non deve leggere tutta la rubrica. La ricerca per nome dell'operatore o
     * identificativo della scheda vale su tutto il periodo.
     */
    @GetMapping("/ricevute")
    PaginaSchedeRicevute ricevute(IdentitaAutenticata attore, @RequestParam(required = false) Integer anno,
                                   @RequestParam(required = false) Integer trimestre,
                                   @RequestParam(required = false) String testo,
                                   @RequestParam(required = false) String pagina,
                                   @RequestParam(required = false) String dimensione) {
        ParametriElenco parametri = new ParametriElenco();
        String cercato = parametri.testo(testo);
        Paginazione paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        Pagina<SchedaSintesi> elenco = schede.elencoSchedeRicevute(attore, periodo(anno, trimestre), cercato,
                paginazione);
        Set<UUID> operatori = elenco.elementi().stream().map(SchedaSintesi::operatoreId).collect(Collectors.toSet());
        return new PaginaSchedeRicevute(elenco.elementi(), elenco.pagina(), elenco.dimensione(), elenco.totale(),
                nomiAccount.nominativi(operatori));
    }

    /**
     * Riepiloga per il Banco il numero di schede ricevute e i conteggi dichiarati per categoria. Le schede si
     * consultano una pagina alla volta da {@code /ricevute}.
     */
    @GetMapping("/ricevute/riepilogo")
    RiepilogoRicevute riepilogo(IdentitaAutenticata attore, @RequestParam(required = false) Integer anno,
                              @RequestParam(required = false) Integer trimestre) {
        var riepilogo = schede.riepilogaSchede(attore, periodo(anno, trimestre));
        var totali = riepilogo.conteggi().entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, voce -> voce.getValue().toString()));
        return new RiepilogoRicevute(riepilogo.schede().size(), totali);
    }

    /** Restituisce la scheda al titolare o al Banco autorizzato, con la versione in vigore. */
    @GetMapping("/{id}")
    SchedaOperatore dettaglio(IdentitaAutenticata attore, @PathVariable UUID id) {
        return schede.consultaSchedaOperatore(attore, id);
    }

    /** Dice all'operatore se ora può rettificare le schede inviate e fino a quando. */
    @GetMapping("/rettifica")
    DisponibilitaRettificaJson disponibilitaRettifica(IdentitaAutenticata attore) {
        return DisponibilitaRettificaJson.da(rettifiche.disponibilita(attore));
    }

    /**
     * Sostituisce i dati della scheda con quelli rettificati dal titolare. {@code versione} è il numero della versione
     * da cui parte la rettifica: se nel frattempo ne è entrata in vigore un'altra la richiesta riceve 409.
     */
    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    RicevutaRettifica rettifica(IdentitaAutenticata attore, @PathVariable UUID id,
                                @RequestParam(required = false) Integer versione, InputStream corpo)
            throws IOException {
        return new RicevutaRettifica(id, rettifiche.rettifica(attore, id, versione, lettore.leggi(corpo)));
    }

    /** Traduce i parametri di periodo in un riferimento valido, segnalando i campi da correggere. */
    private static Trimestre periodo(Integer anno, Integer trimestre) {
        try {
            return PeriodoRendicontazione.leggi(anno, trimestre);
        } catch (DatiConteggiNonValidiException ex) {
            throw new DatiSchedaNonValidiException(ex.campi());
        }
    }

    /** Espone i soli messaggi controllati della validazione. */
    @ExceptionHandler(DatiSchedaNonValidiException.class)
    ResponseEntity<ErroreApi> datiNonValidi(DatiSchedaNonValidiException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla i campi della scheda", ex.campi());
    }

    /** Segnala un parametro di URL malformato senza restituirne il valore. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErroreApi> parametroNonValido(MethodArgumentTypeMismatchException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla i parametri",
                Map.of(ex.getName(), "Formato non valido"));
    }

    /** Segnala un invio già registrato nel periodo, senza modificare la scheda salvata. */
    @ExceptionHandler(SchedaGiaInviataException.class)
    ResponseEntity<ErroreApi> giaInviata() {
        return ErroreApi.risposta(HttpStatus.CONFLICT, "Esiste già una scheda inviata per questo trimestre");
    }

    /** Segnala che il Banco non ha ancora pubblicato la configurazione di categorie per il trimestre. */
    @ExceptionHandler(ConfigurazioneTrimestreAssenteException.class)
    ResponseEntity<ErroreApi> configurazioneAssente(ConfigurazioneTrimestreAssenteException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** Segnala l'assenza della scheda richiesta. */
    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ErroreApi> nonTrovata() {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, "Scheda non trovata");
    }

    /** Metadati del tracciato e della configurazione di categorie applicabile per il periodo selezionato. */
    record Modulo(
            Trimestre trimestre,
            String tracciato,
            String versione,
            List<CampoJson> campi,
            ConfigurazioneModuloJson configurazioneCategorie) {}

    /** Campo compilabile del modulo. */
    record CampoJson(String nome, String tipo, boolean obbligatorio) {

        static CampoJson da(Campo campo) {
            return new CampoJson(campo.nome(), campo.tipo(), campo.obbligatorio());
        }
    }

    /** Versione di categorie applicata al modulo e le sue voci. */
    record ConfigurazioneModuloJson(String codiceVersione, String stato, List<VoceCategoriaJson> categorie) {

        static ConfigurazioneModuloJson da(ConfigurazioneModulo configurazione) {
            return new ConfigurazioneModuloJson(configurazione.codiceVersione(), configurazione.stato().name(),
                    VoceCategoriaJson.di(configurazione.categorie()));
        }
    }

    /** Conferma del primo invio accettato. */
    record Ricevuta(UUID id, Trimestre trimestre) {}

    /** Conferma della rettifica accettata, con la versione ora in vigore. */
    record RicevutaRettifica(UUID id, VersioneScheda versione) {}

    /**
     * Numero di schede ricevute e totali in stringhe decimali, per preservarne la precisione anche nei client
     * JavaScript.
     */
    record RiepilogoRicevute(int numeroSchede, Map<String, String> conteggi) {}

    /**
     * Pagina delle schede ricevute con i nominativi dei loro titolari; un titolare sconosciuto non ha voce.
     */
    record PaginaSchedeRicevute(List<SchedaSintesi> elementi, int pagina, int dimensione, long totale,
            Map<UUID, Nominativo> operatori) {}

    /** Pagina delle schede proprie con gli anni in cui l'operatore ne ha inviate. */
    record PaginaSchedeOperatore(List<SchedaSintesi> elementi, int pagina, int dimensione, long totale,
            List<Integer> anni) {}
}
