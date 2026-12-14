package it.unina.picus.registro.web;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.registro.interno.applicazione.ConsultazioneRegistro;
import it.unina.picus.registro.interno.applicazione.VoceConsultata;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Consultazione del registro delle operazioni da parte del Banco, con le impostazioni sbloccate: le voci a pagine e
 * l'elenco delle operazioni, degli esiti e dei ruoli con i nomi da mostrare. Il registro non ha comandi: nessuna voce
 * si modifica o si cancella da qui.
 */
@RestController
@RequestMapping(value = "/api/registro", produces = MediaType.APPLICATION_JSON_VALUE)
class RegistroOperazioniController {

    private static final Map<RuoloUtente, String> RUOLI =
            Map.of(RuoloUtente.BANCO, "Banco", RuoloUtente.OPT, "OPT", RuoloUtente.OPERATORE, "Operatore");
    /** Nome di una voce storica il cui codice non è più nel catalogo: il Banco non vede mai codici tecnici. */
    private static final String OPERAZIONE_RITIRATA = "Operazione non più prevista";

    private final ConsultazioneRegistro registro;
    private final PercorsiTracciati percorsi;

    RegistroOperazioniController(ConsultazioneRegistro registro, PercorsiTracciati percorsi) {
        this.registro = registro;
        this.percorsi = percorsi;
    }

    /**
     * Restituisce una pagina del registro dalla voce più recente.
     *
     * @param attore identità verificata del Banco
     * @param dal primo giorno compreso, ora di Roma ({@code 2026-03-14}); facoltativo
     * @param al ultimo giorno compreso, ora di Roma; facoltativo
     * @param gruppo codice del gruppo di operazioni; facoltativo
     * @param operazione codice dell'operazione; facoltativo
     * @param esito codice dell'esito, oppure {@value CriteriRegistro#NON_RIUSCITE}; facoltativo
     * @param ruolo ruolo dell'account ({@code BANCO}, {@code OPT}, {@code OPERATORE}); facoltativo
     * @param account identificativo dell'account; facoltativo
     * @param pagina numero della pagina, da zero; facoltativo
     * @param dimensione voci per pagina, da 1 a 100 (predefinite 20); facoltativo
     * @return voci della pagina con il totale
     */
    @GetMapping("/operazioni")
    public Pagina<VoceJson> elenca(IdentitaAutenticata attore, @RequestParam(required = false) String dal,
            @RequestParam(required = false) String al, @RequestParam(required = false) String gruppo,
            @RequestParam(required = false) String operazione, @RequestParam(required = false) String esito,
            @RequestParam(required = false) String ruolo, @RequestParam(required = false) String account,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        ParametriElenco parametri = new ParametriElenco();
        FiltroRegistro filtro = CriteriRegistro.leggi(parametri, percorsi,
                new CriteriRegistro.Richiesta(dal, al, gruppo, operazione, esito, ruolo, account));
        Paginazione paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        return registro.consulta(attore, filtro, paginazione).map(this::voce);
    }

    /**
     * Restituisce le operazioni tracciate per gruppo, gli esiti, i ruoli e il periodo di conservazione.
     *
     * @param attore identità verificata del Banco
     * @return elenco delle scelte per i filtri
     */
    @GetMapping("/catalogo")
    public CatalogoJson catalogo(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore.ruolo() == RuoloUtente.BANCO, "Registro delle operazioni riservato al Banco");
        List<GruppoJson> gruppi = percorsi.catalogo().entrySet().stream()
                .map(gruppo -> new GruppoJson(gruppo.getKey().name(), gruppo.getKey().etichetta(),
                        gruppo.getValue().stream().map(op -> new SceltaJson(op.codice(), op.etichetta())).toList()))
                .toList();
        List<SceltaJson> esiti = Arrays.stream(EsitoOperazione.values())
                .map(esito -> new SceltaJson(esito.name(), esito.etichetta())).toList();
        List<SceltaJson> ruoli = Arrays.stream(RuoloUtente.values())
                .map(ruolo -> new SceltaJson(ruolo.name(), RUOLI.get(ruolo))).toList();
        return new CatalogoJson(gruppi, esiti, ruoli, registro.mesiDiConservazione());
    }

    private VoceJson voce(VoceConsultata voce) {
        String etichetta = percorsi.operazione(voce.operazione()).map(OperazioneTracciata::etichetta)
                .orElse(OPERAZIONE_RITIRATA);
        AccountJson account = voce.accountId() == null ? null : new AccountJson(voce.accountId(), voce.nomeAccount());
        return new VoceJson(voce.id(), voce.istante(), voce.operazione(), etichetta, voce.esito().name(),
                voce.esito().etichetta(), account, voce.ruolo() == null ? null : voce.ruolo().name(),
                voce.ruolo() == null ? null : RUOLI.get(voce.ruolo()), voce.indirizzoIp(), voce.risorsa());
    }

    /**
     * Voce del registro con i nomi da mostrare.
     *
     * @param id identificativo progressivo della voce
     * @param istante istante dell'operazione
     * @param operazione codice dell'operazione
     * @param etichettaOperazione nome dell'operazione; per un codice tolto dal catalogo, un nome di ripiego
     * @param esito codice dell'esito
     * @param etichettaEsito nome dell'esito
     * @param account account che ha eseguito l'operazione; {@code null} se non noto
     * @param ruolo codice del ruolo; {@code null} se non noto
     * @param etichettaRuolo nome del ruolo; {@code null} se non noto
     * @param indirizzoIp indirizzo IP del client; {@code null} se non disponibile
     * @param risorsa identificativo della risorsa coinvolta; {@code null} se non indicato
     */
    record VoceJson(long id, Instant istante, String operazione, String etichettaOperazione, String esito,
            String etichettaEsito, AccountJson account, String ruolo, String etichettaRuolo, String indirizzoIp,
            String risorsa) {
    }

    /**
     * Account di una voce.
     *
     * @param id identificativo dell'account
     * @param nome nome visualizzato; {@code null} se l'account non esiste più
     */
    record AccountJson(UUID id, String nome) {
    }

    /**
     * Scelte dei filtri del registro.
     *
     * @param gruppi operazioni per gruppo, nell'ordine in cui mostrarle
     * @param esiti esiti possibili
     * @param ruoli ruoli degli account
     * @param conservazioneMesi mesi per cui il registro conserva le voci
     */
    record CatalogoJson(List<GruppoJson> gruppi, List<SceltaJson> esiti, List<SceltaJson> ruoli,
            int conservazioneMesi) {
    }

    /**
     * Gruppo di operazioni.
     *
     * @param codice codice del gruppo
     * @param etichetta nome del gruppo
     * @param operazioni operazioni del gruppo, per nome
     */
    record GruppoJson(String codice, String etichetta, List<SceltaJson> operazioni) {
    }

    /**
     * Una scelta di un filtro.
     *
     * @param codice valore da inviare
     * @param etichetta nome da mostrare
     */
    record SceltaJson(String codice, String etichetta) {
    }
}
