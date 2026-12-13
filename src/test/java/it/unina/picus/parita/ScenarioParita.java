package it.unina.picus.parita;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.shared.DatiSintetici;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lo scenario unico della prova di parità (CONTRATTI §9), eseguito come lo esegue il browser: richieste HTTP alle API
 * del monitoraggio con la sessione di un account e il token CSRF. Lo stesso codice gira sul percorso locale e su
 * quello che inoltra al servizio: cambia solo il contesto Spring di chi lo usa.
 *
 * <p>Partecipanti: il Banco, tre operatori e due OPT, creati direttamente nel database con {@link DatiSintetici}. Il
 * trimestre è l'ultimo concluso secondo l'orologio vero del server, letto dalla prima risposta: è il solo che operatori
 * e OPT inviano per la prima volta, e il servizio non ha un calendario da spostare.</p>
 *
 * <p>Passi: periodi, regole e figure professionali del Banco (una rinominata e una nuova, dichiarata con un'altra
 * nella scheda dell'operatore 1; accesso negato a un operatore); moduli; invii di due operatori e di una OPT (più un
 * invio ripetuto, 409);
 * scheda, storico, quadro e invii del trimestre; revoca dell'operatore 2, che ha già inviato, con l'API del Banco
 * (così sul percorso remoto il servizio riceve {@code AccountAggiornato}); invio dell'operatore 3, che completa il
 * trimestre e produce l'avviso {@code SCHEDE_TRIMESTRE_COMPLETE}; rettifica rifiutata, apertura delle rettifiche degli
 * operatori con scadenza, rettifica accettata, rettifica su versione superata e rettifica OPT rifiutata; salvataggio
 * delle regole delle OPT; accesso negato a una OPT; i tre download e gli anni con schede. Le 17 API del browser sono
 * tutte coperte.</p>
 */
final class ScenarioParita {

    static final String SCHEDE = "/api/monitoraggio/schede";
    static final String TRIMESTRI = "/api/monitoraggio/trimestri";
    static final String REGOLE_OPT = "/api/monitoraggio/configurazione-opt";
    static final String REGOLE_SCHEDE = "/api/monitoraggio/configurazione-schede";
    static final String FIGURE = "/api/monitoraggio/configurazione-figure";
    /** Scadenza delle rettifiche degli operatori scelta dal Banco: futura e conservata nel risultato. */
    static final String SCADENZA_RETTIFICHE = "2027-06-30T16:00:00Z";

    private static final List<String> INTESTAZIONI = List.of("Content-Type", "Content-Disposition", "Location",
            "Retry-After");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final JsonNodeFactory NODI = JsonNodeFactory.instance;

    private static final String ATTIVITA = """
            "attivita":{"nuclei":{"incontrati":%d,"serviziPubblici":9,"serviziPrivati":3},
            "destinatari":{"donne":31,"uomini":27},"eta":{"minori":12,"da18a29":9,"da30a64":29,"da65":8},
            "diCui":{"disabilita":4,"paesiTerzi":6,"stranieriMinoranze":9,"senzaDimora":2}}""";
    private static final String ATTIVITA_OPT = """
            {"attivita":{"nuclei":{"incontrati":%d,"serviziPubblici":2,"serviziPrivati":1},
            "destinatari":{"donne":5,"uomini":4},"eta":{"minori":2,"da18a29":3,"da30a64":4,"da65":0},
            "diCui":{"disabilita":1,"paesiTerzi":1,"stranieriMinoranze":1,"senzaDimora":1}}}""";
    private static final String INQUADRAMENTO = """
            "inquadramento":{"luogoNascita":"Napoli","dataNascita":"%s",
            "contratto":"%s","livello":"%s","costoOrario":%s},"figure":[%s]""";
    private static final String ASSISTENTE = FigureDiProva.ASSISTENTE_SOCIALE.toString();
    private static final String PSICOLOGO = FigureDiProva.PSICOLOGO.toString();
    private static final String MEDIATORE = FigureDiProva.MEDIATORE.toString();

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final SegnaliRegistrati segnali;
    private final NormalizzatoreParita normalizzatore = new NormalizzatoreParita();
    private final RisultatoParita risultato = RisultatoParita.nuovo();
    private final Map<String, Integer> statiAttesi = new LinkedHashMap<>();
    private final Map<String, UUID> account = new LinkedHashMap<>();

    /**
     * @param mvc MockMvc del contesto, con la catena di sicurezza di PICUS
     * @param jdbc database di PICUS
     * @param segnali raccolta dei segnali SSE del contesto
     */
    ScenarioParita(MockMvc mvc, JdbcTemplate jdbc, SegnaliRegistrati segnali) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.segnali = segnali;
        normalizzatore.conserva(SCADENZA_RETTIFICHE);
        normalizzatore.nomina(FigureDiProva.ASSISTENTE_SOCIALE, "figura-assistente-sociale");
        normalizzatore.nomina(FigureDiProva.PSICOLOGO, "figura-psicologo");
        normalizzatore.nomina(FigureDiProva.MEDIATORE, "figura-mediatore");
    }

    /**
     * Crea gli account dello scenario, tutti attivi. Va chiamato sul database già svuotato e, sul percorso remoto,
     * prima di avviare il servizio, che li legge da {@code GET /interno/compilatori} all'avvio.
     *
     * @return gli account per nome stabile: banco, operatore1..3, opt1..2
     */
    Map<String, UUID> prepara() {
        DatiSintetici dati = new DatiSintetici(jdbc);
        partecipante("banco", dati.banco("Banco Parità"));
        partecipante("operatore1", operatore(dati, "Paola Primo", "INTERNO_BANCO", "PRMPLA80A41F839A"));
        partecipante("operatore2", operatore(dati, "Sergio Secondo", "ESTERNO_PAGATO_BANCO", "SCNSRG81B02F839B"));
        partecipante("operatore3", operatore(dati, "Teresa Terzo", "INTERNO_BANCO", "TRZTRS82C43F839C"));
        partecipante("opt1", opt(dati, "OPT Parità Prima", "S-PARITA-1"));
        partecipante("opt2", opt(dati, "OPT Parità Seconda", "S-PARITA-2"));
        return Map.copyOf(account);
    }

    /**
     * Esegue i passi dello scenario. Sul percorso remoto i segnali e gli avvisi arrivano dalla coda: si attendono fino
     * a {@code segnaliAttesi} e {@code avvisiAttesi}, al massimo per {@code attesaMassima}.
     *
     * @param attesa attese proprie del percorso remoto
     * @param segnaliAttesi segnali attesi alla fine, 0 se non si conoscono
     * @param avvisiAttesi avvisi attesi alla fine, 0 se non si conoscono
     * @param attesaMassima attesa massima di segnali e avvisi
     * @return il risultato normalizzato
     * @throws Exception se una richiesta non parte
     */
    RisultatoParita esegui(AttesaServizio attesa, int segnaliAttesi, int avvisiAttesi, Duration attesaMassima)
            throws Exception {
        MvcResult anni = chiama("anni-iniziali", "banco", get(TRIMESTRI), 200);
        int anno = numero(anni, "$.ultimoConcluso.anno");
        int numero = numero(anni, "$.ultimoConcluso.numero");
        String trimestre = "?anno=" + anno + "&trimestre=" + numero;
        String quadro = TRIMESTRI + "/" + anno + "/" + numero;

        long revisioneOpt = numero(chiama("regole-opt-lette", "banco", get(REGOLE_OPT), 200), "$.versioneRecord");
        long revisioneSchede = numero(chiama("regole-schede-lette", "banco", get(REGOLE_SCHEDE), 200),
                "$.versioneRecord");
        long revisioneFigure = numero(chiama("figure-lette", "banco", get(FIGURE), 200), "$.versioneRecord");
        chiama("figure-negate-operatore1", "operatore1", get(FIGURE), 403);
        String educatore = JsonPath.read(chiama("figure-salvate", "banco", json(put(FIGURE), """
                {"figure":[{"id":"%s","nome":"Assistente sociale","attiva":true},
                {"id":"%s","nome":"Psicologa o psicologo","attiva":true},
                {"id":"%s","nome":"Mediatore socio culturale","attiva":true},
                {"nome":"Educatore professionale","attiva":true}],"versioneRecord":%d}"""
                .formatted(ASSISTENTE, PSICOLOGO, MEDIATORE, revisioneFigure)), 200).getResponse()
                .getContentAsString(), "$.figure[3].id");
        chiama("modulo-operatore1", "operatore1", get(SCHEDE + "/modulo" + trimestre), 200);
        chiama("modulo-opt1-predefinito", "opt1", get(SCHEDE + "/modulo"), 200);

        String schedaUno = schedaOperatore(24, "1980-01-01", "PART_TIME_INDETERMINATO", "D1", "18.4",
                voce(ASSISTENTE, "100"), voce(educatore, "26.5"));
        String schedaOperatore1 = id(chiama("invio-operatore1", "operatore1", json(post(SCHEDE + trimestre),
                schedaUno), 201));
        chiama("invio-operatore1-ripetuto", "operatore1", json(post(SCHEDE + trimestre), schedaUno), 409);
        chiama("invio-operatore2", "operatore2", json(post(SCHEDE + trimestre), schedaOperatore(18, "1981-02-02",
                "FULL_TIME_INDETERMINATO", "D2", "21.5", voce(PSICOLOGO, "150"))), 201);
        String schedaOpt = id(chiama("invio-opt1", "opt1", json(post(SCHEDE + trimestre),
                ATTIVITA_OPT.formatted(10)), 201));

        chiama("scheda-operatore1", "operatore1", get(SCHEDE + "/" + schedaOperatore1), 200);
        chiama("schede-mie-operatore1", "operatore1", get(SCHEDE + "/mie"), 200);
        chiama("quadro-parziale", "banco", get(quadro), 200);
        chiama("invii-operatori-parziali", "banco", get(quadro + "/invii"), 200);
        chiama("invii-opt-mancanti", "banco", get(quadro + "/invii?tipo=opt&stato=mancanti"), 200);
        chiama("quadro-negato-opt", "opt1", get(quadro), 403);

        chiama("revoca-operatore2", "banco", post("/api/operatori/" + account.get("operatore2") + "/revoca"), 200);
        attesa.dopoRevoca(account.get("operatore2"));
        chiama("invio-operatore3", "operatore3", json(post(SCHEDE + trimestre), schedaOperatore(31, "1982-03-03",
                "FULL_TIME_DETERMINATO", "C3", "16.2", voce(MEDIATORE, "98.25"))), 201);
        chiama("quadro-completo", "banco", get(quadro), 200);
        chiama("invii-operatori-completi", "banco", get(quadro + "/invii"), 200);

        String rettifica = schedaOperatore(30, "1980-01-01", "PART_TIME_INDETERMINATO", "D1", "18.4",
                voce(ASSISTENTE, "103.5"), voce(educatore, "26.5"));
        chiama("rettifica-chiusa", "operatore1", json(put(SCHEDE + "/" + schedaOperatore1 + "?versione=1"),
                rettifica), 409);
        chiama("regole-schede-aperte", "banco", json(put(REGOLE_SCHEDE),
                "{\"correzioniAbilitate\":true,\"scadenzaCorrezioni\":\"%s\",\"versioneRecord\":%d}"
                        .formatted(SCADENZA_RETTIFICHE, revisioneSchede)), 200);
        chiama("modulo-operatore1-rettificabile", "operatore1", get(SCHEDE + "/modulo" + trimestre), 200);
        chiama("rettifica-operatore1", "operatore1", json(put(SCHEDE + "/" + schedaOperatore1 + "?versione=1"),
                rettifica), 200);
        chiama("rettifica-superata", "operatore1", json(put(SCHEDE + "/" + schedaOperatore1 + "?versione=1"),
                rettifica.replace("\"ore\":103.5", "\"ore\":104.5")), 409);
        chiama("rettifica-opt-chiusa", "opt1", json(put(SCHEDE + "/" + schedaOpt + "?versione=1"),
                ATTIVITA_OPT.formatted(11)), 409);
        chiama("regole-opt-salvate", "banco", json(put(REGOLE_OPT),
                "{\"correzioniAbilitate\":false,\"scadenzaCorrezioni\":null,\"versioneRecord\":%d}"
                        .formatted(revisioneOpt)), 200);
        chiama("scheda-operatore1-banco", "banco", get(SCHEDE + "/" + schedaOperatore1), 200);

        scarica("excel-scheda-operatore1", "operatore1", SCHEDE + "/" + schedaOperatore1 + "/excel", false);
        scarica("excel-scheda-opt1-banco", "banco", SCHEDE + "/" + schedaOpt + "/excel", false);
        scarica("totali-trimestre", "banco", quadro + "/totali.xlsx", false);
        scarica("schede-trimestre", "banco", quadro + "/schede.zip", true);
        chiama("anni-finali", "banco", get(TRIMESTRI), 200);

        segnali.attendi(segnaliAttesi, attesaMassima);
        ArrayNode avvisi = avvisi(avvisiAttesi, attesaMassima);
        risultato.completa(segnali.json(normalizzatore), avvisi);
        return risultato;
    }

    /** {@return i passi con uno stato HTTP diverso da quello atteso, come «passo: atteso X, ottenuto Y»} */
    List<String> statiInattesi() {
        List<String> inattesi = new ArrayList<>();
        statiAttesi.forEach((passo, atteso) -> {
            int ottenuto = risultato.passo(passo).get("stato").asInt();
            if (ottenuto != atteso) {
                inattesi.add(passo + ": atteso " + atteso + ", ottenuto " + ottenuto);
            }
        });
        return inattesi;
    }

    private MvcResult chiama(String passo, String attore, MockHttpServletRequestBuilder richiesta, int statoAtteso)
            throws Exception {
        MvcResult esito = esegui(attore, richiesta);
        statiAttesi.put(passo, statoAtteso);
        ObjectNode registrato = passo(passo, attore, esito);
        registrato.set("corpo", corpo(esito.getResponse()));
        risultato.aggiungiPasso(registrato);
        return esito;
    }

    private void scarica(String passo, String attore, String percorso, boolean zip) throws Exception {
        MvcResult esito = esegui(attore, get(percorso));
        statiAttesi.put(passo, 200);
        ObjectNode registrato = passo(passo, attore, esito);
        MockHttpServletResponse risposta = esito.getResponse();
        byte[] file = risposta.getContentAsByteArray();
        if (risposta.getStatus() == 200 && file.length > 0) {
            registrato.set("corpo", normalizzatore.json(zip ? ContenutoEsportazioni.zip(file, normalizzatore)
                    : ContenutoEsportazioni.excel(file, normalizzatore)));
        } else {
            registrato.set("corpo", corpo(risposta));
        }
        risultato.aggiungiPasso(registrato);
    }

    private MvcResult esegui(String attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        UUID id = account.get(attore);
        return mvc.perform(richiesta.with(user(id.toString()).roles(ruolo(attore))).with(csrf())).andReturn();
    }

    private ObjectNode passo(String nome, String attore, MvcResult esito) {
        MockHttpServletResponse risposta = esito.getResponse();
        String query = esito.getRequest().getQueryString();
        ObjectNode passo = NODI.objectNode();
        passo.put("passo", nome);
        passo.put("attore", attore);
        passo.put("metodo", esito.getRequest().getMethod());
        passo.put("percorso", normalizzatore.testo(esito.getRequest().getRequestURI()
                + (query == null ? "" : "?" + query)));
        passo.put("stato", risposta.getStatus());
        ObjectNode intestazioni = passo.putObject("intestazioni");
        for (String nomeIntestazione : INTESTAZIONI) {
            String valore = risposta.getHeader(nomeIntestazione);
            if (valore != null) {
                intestazioni.put(nomeIntestazione, normalizzatore.testo("Content-Type".equals(nomeIntestazione)
                        ? tipoSenzaParametri(valore) : valore));
            }
        }
        return passo;
    }

    /** Il corpo in JSON normalizzato; un corpo vuoto è {@code null}, uno non JSON resta testo normalizzato. */
    private JsonNode corpo(MockHttpServletResponse risposta) throws Exception {
        String testo = risposta.getContentAsString(StandardCharsets.UTF_8);
        if (testo.isBlank()) {
            return NODI.nullNode();
        }
        String tipo = risposta.getContentType();
        if (tipo != null && tipo.toLowerCase(Locale.ROOT).contains("json")) {
            return normalizzatore.json(JSON.readTree(testo));
        }
        return NODI.stringNode(normalizzatore.testo(testo));
    }

    /**
     * Gli avvisi del trimestre registrati per gli account del Banco, attesi fino a {@code attesi} sul percorso remoto.
     */
    private ArrayNode avvisi(int attesi, Duration massimo) {
        String sql = """
                select tipo, anno, trimestre, progressivo, destinatario_id from comunicazioni_avvisi_operativi
                where tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')
                """;
        if (jdbc.queryForList(sql).size() < attesi) {
            try {
                Awaitility.await().atMost(massimo).pollInterval(Duration.ofMillis(200))
                        .until(() -> jdbc.queryForList(sql).size() >= attesi);
            } catch (ConditionTimeoutException scaduta) {
                // Il confronto riporta gli avvisi mancanti.
            }
        }
        List<ObjectNode> righe = new ArrayList<>(jdbc.query(sql, (riga, indice) -> {
            ObjectNode avviso = NODI.objectNode();
            avviso.put("tipo", riga.getString("tipo"));
            avviso.put("anno", riga.getInt("anno"));
            avviso.put("trimestre", riga.getInt("trimestre"));
            avviso.put("progressivo", riga.getInt("progressivo"));
            avviso.put("destinatario", normalizzatore.id(riga.getObject("destinatario_id", UUID.class)));
            return avviso;
        }));
        righe.sort(Comparator.comparing(ObjectNode::toString));
        ArrayNode elenco = NODI.arrayNode();
        righe.forEach(elenco::add);
        return elenco;
    }

    private void partecipante(String nome, UUID id) {
        account.put(nome, id);
        normalizzatore.nomina(id, nome);
    }

    private UUID operatore(DatiSintetici dati, String nome, String tipologia, String codiceFiscale) {
        UUID id = dati.operatore(nome, tipologia, "napoli", false);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = ? where account_id = ?", codiceFiscale, id);
        return id;
    }

    /** Codice struttura fisso: quello di {@link DatiSintetici} deriva dall'identificativo, che cambia a ogni prova. */
    private UUID opt(DatiSintetici dati, String nome, String codiceStruttura) {
        UUID id = dati.opt(nome, "napoli");
        jdbc.update("update utenze_profili_opt set codice_struttura = ? where account_id = ?", codiceStruttura, id);
        return id;
    }

    private static String ruolo(String attore) {
        if ("banco".equals(attore)) {
            return "BANCO";
        }
        return attore.startsWith("opt") ? "OPT" : "OPERATORE";
    }

    private static String schedaOperatore(int incontrati, String dataNascita, String contratto, String livello,
            String costoOrario, String... figure) {
        return "{" + INQUADRAMENTO.formatted(dataNascita, contratto, livello, costoOrario, String.join(",", figure))
                + "," + ATTIVITA.formatted(incontrati) + "}";
    }

    private static String voce(String figura, String ore) {
        return "{\"figura\":\"%s\",\"ore\":%s}".formatted(figura, ore);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }

    private static String tipoSenzaParametri(String tipo) {
        int separatore = tipo.indexOf(';');
        return (separatore < 0 ? tipo : tipo.substring(0, separatore)).strip().toLowerCase(Locale.ROOT);
    }

    private static String id(MvcResult esito) throws Exception {
        return JsonPath.read(testoDi(esito), "$.id");
    }

    private static int numero(MvcResult esito, String percorso) throws Exception {
        Object valore = JsonPath.read(testoDi(esito), percorso);
        if (!(valore instanceof Number numero)) {
            throw new AssertionError("Valore non numerico in " + percorso + ": " + valore);
        }
        return numero.intValue();
    }

    private static String testoDi(MvcResult esito) throws Exception {
        MockHttpServletResponse risposta = esito.getResponse();
        String testo = risposta.getContentAsString(StandardCharsets.UTF_8);
        if (risposta.getStatus() >= 300 || testo.isBlank()) {
            throw new AssertionError("Lo scenario non può proseguire: " + esito.getRequest().getMethod() + " "
                    + esito.getRequest().getRequestURI() + " ha risposto " + risposta.getStatus() + " " + testo);
        }
        return testo;
    }

    /** Attese proprie del percorso remoto, dove i cambi di utenze arrivano al servizio dalla coda. */
    interface AttesaServizio {

        /** Nessuna attesa: il percorso locale legge le utenze nella stessa transazione. */
        AttesaServizio NESSUNA = account -> {
        };

        /**
         * Dopo la revoca di un account, prima del passo successivo.
         *
         * @param account account revocato
         */
        void dopoRevoca(UUID account);
    }
}
