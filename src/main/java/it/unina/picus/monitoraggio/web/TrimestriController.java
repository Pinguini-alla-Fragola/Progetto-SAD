package it.unina.picus.monitoraggio.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.monitoraggio.interno.applicazione.EsportazioneSchede;
import it.unina.picus.monitoraggio.interno.applicazione.FiltroInvii;
import it.unina.picus.monitoraggio.interno.applicazione.Invio;
import it.unina.picus.monitoraggio.interno.applicazione.RiepilogoTrimestre;
import it.unina.picus.monitoraggio.interno.applicazione.RiepilogoTrimestre.Avanzamento;
import it.unina.picus.monitoraggio.interno.applicazione.RiepilogoTrimestri;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.OreTipologia;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.Voce;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Monitoraggio di un trimestre per il Banco: totali di operatori e OPT, ore e costo per figura professionale, chi ha
 * inviato la scheda e chi no, e i download in Excel dei totali e di tutte le schede.
 */
@RestController
@RequestMapping(value = "/api/monitoraggio/trimestri/{anno}/{trimestre}", produces = MediaType.APPLICATION_JSON_VALUE)
class TrimestriController {

    private static final Map<String, TipoScheda> TIPI = Map.of("operatori", TipoScheda.OPERATORE, "opt", TipoScheda.OPT);
    private static final Map<String, FiltroInvii> STATI = Map.of(
            "tutti", FiltroInvii.TUTTI, "inviate", FiltroInvii.INVIATE, "mancanti", FiltroInvii.MANCANTI);

    private final RiepilogoTrimestri riepiloghi;
    private final EsportazioneSchede esportazione;

    TrimestriController(RiepilogoTrimestri riepiloghi, EsportazioneSchede esportazione) {
        this.riepiloghi = riepiloghi;
        this.esportazione = esportazione;
    }

    @GetMapping
    RiepilogoJson riepilogo(IdentitaAutenticata attore, @PathVariable Integer anno, @PathVariable Integer trimestre) {
        return RiepilogoJson.da(riepiloghi.riepilogo(attore, Trimestre.leggi(anno, trimestre)));
    }

    /**
     * @param tipo {@code operatori} (predefinito) oppure {@code opt}
     * @param stato {@code tutti} (predefinito), {@code inviate} oppure {@code mancanti}
     * @param testo parole da cercare nel nome o nel riferimento
     * @param pagina numero della pagina, da zero
     * @param dimensione righe per pagina
     * @return una pagina degli account attesi, prima chi deve ancora inviare
     */
    @GetMapping("/invii")
    Pagina<InvioJson> invii(IdentitaAutenticata attore, @PathVariable Integer anno, @PathVariable Integer trimestre,
            @RequestParam(required = false) String tipo, @RequestParam(required = false) String stato,
            @RequestParam(required = false) String testo, @RequestParam(required = false) String pagina,
            @RequestParam(required = false) String dimensione) {
        ParametriElenco parametri = new ParametriElenco();
        TipoScheda tipoScelto = parametri.scelta("tipo", tipo, TIPI);
        FiltroInvii filtro = parametri.scelta("stato", stato, STATI);
        String cercato = parametri.testo(testo);
        Paginazione paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        return riepiloghi.invii(attore, Trimestre.leggi(anno, trimestre),
                        tipoScelto == null ? TipoScheda.OPERATORE : tipoScelto,
                        filtro == null ? FiltroInvii.TUTTI : filtro, cercato, paginazione)
                .map(InvioJson::da);
    }

    @GetMapping(value = "/totali.xlsx", produces = MediaType.ALL_VALUE)
    ResponseEntity<byte[]> totali(IdentitaAutenticata attore, @PathVariable Integer anno,
            @PathVariable Integer trimestre) {
        return Download.di(esportazione.totali(attore, Trimestre.leggi(anno, trimestre)));
    }

    @GetMapping(value = "/schede.zip", produces = MediaType.ALL_VALUE)
    ResponseEntity<byte[]> schede(IdentitaAutenticata attore, @PathVariable Integer anno,
            @PathVariable Integer trimestre) {
        return Download.di(esportazione.tutte(attore, Trimestre.leggi(anno, trimestre)));
    }

    /**
     * Totali e avanzamento di un tipo di scheda.
     *
     * @param ricevute schede ricevute
     * @param attese schede attese
     * @param voci somma di ogni voce dell'attività
     */
    record SommeJson(long ricevute, long attese, Map<Voce, Long> voci) {

        static SommeJson da(Somme somme, Avanzamento avanzamento) {
            Map<Voce, Long> voci = new EnumMap<>(Voce.class);
            Arrays.stream(Voce.values()).forEach(voce -> voci.put(voce, somme.di(voce)));
            return new SommeJson(avanzamento.ricevute(), avanzamento.attese(), voci);
        }
    }

    /**
     * Ore e costo di una figura professionale.
     *
     * @param tipologia figura professionale
     * @param schede schede degli operatori con quella figura
     * @param ore ore prestate
     * @param costo costo lordo, ore per costo orario, in euro
     */
    record TipologiaJson(TipologiaOperatore tipologia, long schede, BigDecimal ore, BigDecimal costo) {}

    /**
     * Quadro del trimestre.
     *
     * @param trimestre trimestre riepilogato
     * @param operatori schede degli operatori
     * @param opt schede delle OPT
     * @param tipologie ore e costo per figura professionale, sempre tutte e tre
     */
    record RiepilogoJson(Trimestre trimestre, SommeJson operatori, SommeJson opt, List<TipologiaJson> tipologie) {

        static RiepilogoJson da(RiepilogoTrimestre riepilogo) {
            Map<TipologiaOperatore, OreTipologia> perTipologia = new EnumMap<>(TipologiaOperatore.class);
            riepilogo.totali().perTipologia().forEach(riga -> perTipologia.put(riga.tipologia(), riga));
            List<TipologiaJson> tipologie = Arrays.stream(TipologiaOperatore.values())
                    .map(tipologia -> {
                        OreTipologia riga = perTipologia.get(tipologia);
                        return riga == null ? new TipologiaJson(tipologia, 0, BigDecimal.ZERO, BigDecimal.ZERO)
                                : new TipologiaJson(tipologia, riga.schede(), riga.ore(), riga.costo());
                    })
                    .toList();
            return new RiepilogoJson(riepilogo.trimestre(), somme(riepilogo, TipoScheda.OPERATORE),
                    somme(riepilogo, TipoScheda.OPT), tipologie);
        }

        private static SommeJson somme(RiepilogoTrimestre riepilogo, TipoScheda tipo) {
            return SommeJson.da(riepilogo.totali().perTipo().get(tipo), riepilogo.avanzamento().get(tipo));
        }
    }

    /**
     * Riga dell'elenco degli invii.
     *
     * @param id account dell'operatore o dell'OPT
     * @param nome nome dell'account
     * @param riferimento codice della struttura per le OPT, rapporto con il Banco per gli operatori
     * @param omonimo se un altro account dello stesso ruolo ha lo stesso nome
     * @param tipologia figura professionale dichiarata nella scheda; {@code null} per le OPT e se la scheda manca
     * @param schedaId scheda inviata; {@code null} se manca
     * @param inviataIl istante del primo invio; {@code null} se la scheda manca
     * @param rettificataIl istante dell'ultima rettifica; {@code null} se non c'è
     */
    record InvioJson(UUID id, String nome, String riferimento, boolean omonimo, TipologiaOperatore tipologia,
            UUID schedaId, Instant inviataIl, Instant rettificataIl) {

        static InvioJson da(Invio invio) {
            if (invio.scheda() == null) {
                return new InvioJson(invio.accountId(), invio.nome(), invio.riferimento(), invio.omonimo(), null, null,
                        null, null);
            }
            return new InvioJson(invio.accountId(), invio.nome(), invio.riferimento(), invio.omonimo(),
                    invio.tipologia(), invio.scheda().id(), invio.scheda().inviataIl(),
                    invio.scheda().versione().rettificataIl());
        }
    }
}
