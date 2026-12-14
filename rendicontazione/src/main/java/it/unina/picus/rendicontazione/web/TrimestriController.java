package it.unina.picus.rendicontazione.web;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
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

import it.unina.picus.rendicontazione.applicazione.LimiteEsportazioni;
import it.unina.picus.rendicontazione.applicazione.FiltroInvii;
import it.unina.picus.rendicontazione.applicazione.Invio;
import it.unina.picus.rendicontazione.applicazione.RiepilogoTrimestre;
import it.unina.picus.rendicontazione.applicazione.RiepilogoTrimestre.Avanzamento;
import it.unina.picus.rendicontazione.applicazione.RiepilogoTrimestri;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.TotaliTrimestre.Somme;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.dominio.Voce;
import it.unina.picus.rendicontazione.comune.Pagina;
import it.unina.picus.rendicontazione.comune.Paginazione;
import it.unina.picus.rendicontazione.comune.ParametriElenco;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Monitoraggio di un trimestre per il Banco: totali di operatori e OPT, ore e costo per figura professionale, chi ha
 * inviato la scheda e chi no, e i download in Excel dei totali e di tutte le schede. L'archivio di tutte le schede si
 * scrive in streaming sulla risposta.
 */
@RestController
@RequestMapping(value = "/api/monitoraggio/trimestri/{anno}/{trimestre}", produces = MediaType.APPLICATION_JSON_VALUE)
class TrimestriController {

    private static final Map<String, TipoScheda> TIPI = Map.of("operatori", TipoScheda.OPERATORE, "opt", TipoScheda.OPT);
    private static final Map<String, FiltroInvii> STATI = Map.of(
            "tutti", FiltroInvii.TUTTI, "inviate", FiltroInvii.INVIATE, "mancanti", FiltroInvii.MANCANTI);

    private final RiepilogoTrimestri riepiloghi;
    private final LimiteEsportazioni esportazione;

    TrimestriController(RiepilogoTrimestri riepiloghi, LimiteEsportazioni esportazione) {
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
    void schede(IdentitaAutenticata attore, @PathVariable Integer anno, @PathVariable Integer trimestre,
            HttpServletResponse risposta) throws IOException {
        esportazione.zip(attore, Trimestre.leggi(anno, trimestre), (nome, tipo) -> Download.apri(risposta, nome, tipo));
    }

    /**
     * Totali e avanzamento di un tipo di scheda.
     *
     * @param ricevute schede ricevute
     * @param attese schede attese
     * @param voci somma di ogni voce dell'attività
     * @param destinatari destinatari finali, donne più uomini
     */
    record SommeJson(long ricevute, long attese, Map<Voce, Long> voci, long destinatari) {

        static SommeJson da(Somme somme, Avanzamento avanzamento) {
            return new SommeJson(avanzamento.ricevute(), avanzamento.attese(), somme.voci(), somme.destinatari());
        }
    }

    /**
     * Ore e costo di una figura professionale.
     *
     * @param figura identificativo della figura
     * @param nome nome della figura
     * @param schede schede degli operatori che la dichiarano
     * @param ore ore prestate in questa figura
     * @param costo costo lordo, ore per costo orario, in euro
     */
    record FiguraTotaleJson(UUID figura, String nome, long schede, BigDecimal ore, BigDecimal costo) {}

    /**
     * Ore e costo di tutte le figure professionali, sommati dal server.
     *
     * @param schede schede degli operatori, ciascuna contata una volta anche se dichiara più figure
     * @param ore ore prestate
     * @param costo costo lordo in euro
     */
    record ComplessiveJson(long schede, BigDecimal ore, BigDecimal costo) {}

    /**
     * Quadro del trimestre.
     *
     * @param trimestre trimestre riepilogato
     * @param operatori schede degli operatori
     * @param opt schede delle OPT
     * @param figure ore e costo per figura professionale, nell'ordine dell'elenco del Banco: le figure attive e quelle
     *        spente dichiarate in almeno una scheda del trimestre
     * @param complessive schede, ore e costo di tutte le figure insieme, come nel file dei totali
     * @param verificaCompletezza {@code VERIFICATA} se ricevute e attese degli operatori sono quelle dell'ultima
     *        verifica confermata da Utenze; {@code IN_ATTESA} se il quadro è provvisorio, con i numeri della replica
     */
    record RiepilogoJson(Trimestre trimestre, SommeJson operatori, SommeJson opt, List<FiguraTotaleJson> figure,
            ComplessiveJson complessive, String verificaCompletezza) {

        static RiepilogoJson da(RiepilogoTrimestre riepilogo) {
            List<FiguraTotaleJson> figure = riepilogo.totali().perFigura().stream()
                    .map(riga -> new FiguraTotaleJson(riga.figura(), riga.nome(), riga.schede(), riga.ore(),
                            riga.costo()))
                    .toList();
            var complessive = riepilogo.totali().complessive();
            return new RiepilogoJson(riepilogo.trimestre(), somme(riepilogo, TipoScheda.OPERATORE),
                    somme(riepilogo, TipoScheda.OPT), figure,
                    new ComplessiveJson(complessive.schede(), complessive.ore(), complessive.costo()),
                    riepilogo.completezzaInAttesa() ? "IN_ATTESA" : "VERIFICATA");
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
     * @param figure nomi delle figure professionali dichiarate nella scheda, nell'ordine dell'elenco del Banco; vuoto
     *        per le OPT e se la scheda manca
     * @param schedaId scheda inviata; {@code null} se manca
     * @param inviataIl istante del primo invio; {@code null} se la scheda manca
     * @param rettificataIl istante dell'ultima rettifica; {@code null} se non c'è
     */
    record InvioJson(UUID id, String nome, String riferimento, boolean omonimo, List<String> figure,
            UUID schedaId, Instant inviataIl, Instant rettificataIl) {

        static InvioJson da(Invio invio) {
            if (invio.scheda() == null) {
                return new InvioJson(invio.accountId(), invio.nome(), invio.riferimento(), invio.omonimo(), List.of(),
                        null, null, null);
            }
            return new InvioJson(invio.accountId(), invio.nome(), invio.riferimento(), invio.omonimo(),
                    invio.figure(), invio.scheda().id(), invio.scheda().inviataIl(),
                    invio.scheda().versione().rettificataIl());
        }
    }
}
