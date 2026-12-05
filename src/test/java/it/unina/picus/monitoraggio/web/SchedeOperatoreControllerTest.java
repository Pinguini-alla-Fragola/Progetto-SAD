package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.api.MonitoraggioApi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@IntegrazionePostgresql
@Transactional
class SchedeOperatoreControllerTest {

    private static final String PERCORSO = "/api/monitoraggio/schede-operatore";
    private static final String RIEPILOGO = PERCORSO + "/ricevute/riepilogo";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ApplicationContext contesto;

    private DatiSintetici dati;
    private UUID operatore;

    @BeforeEach
    void preparaOperatore() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        operatore = dati.operatore("Operatore sintetico", "INTERNO_BANCO", "napoli", false);
    }

    @Test
    void nascondeAlloStessoOperatoreSchedeAltruiEAssenti() throws Exception {
        String percorsoScheda = invia("nome", "Nome sintetico").andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");
        String percorsoAssente = PERCORSO + "/" + UUID.randomUUID();
        UUID collega = dati.operatore("Collega sintetico", "INTERNO_BANCO", "napoli", false);
        UUID banco = dati.banco("Banco sintetico");

        mvc.perform(get(percorsoScheda).with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isOk());
        var altrui = mvc.perform(get(percorsoScheda).with(user(collega.toString()).roles("OPERATORE")))
                .andExpect(status().isForbidden()).andReturn().getResponse();
        var assente = mvc.perform(get(percorsoAssente).with(user(collega.toString()).roles("OPERATORE")))
                .andExpect(status().isForbidden()).andReturn().getResponse();
        assertThat(assente.getContentAsString()).isEqualTo(altrui.getContentAsString());
        mvc.perform(get(percorsoAssente).with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @CsvSource({"nome, D800", "tipologiaContratto, DC00"})
    void rifiutaSurrogatiIsolatiSenzaRegistrareLaScheda(String campo, String esadecimale) throws Exception {
        invia(campo, "\\u" + esadecimale)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi." + campo).isString());
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede_operatore where operatore_id = ?",
                Integer.class, operatore)).isZero();
    }

    @Test
    void conservaUnaCoppiaUnicodeValida() throws Exception {
        invia("nome", "\\uD83D\\uDE00").andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select nome from monitoraggio_schede_operatore where operatore_id = ?",
                String.class, operatore)).isEqualTo("\uD83D\uDE00");
    }

    @Test
    void riepilogaLeSchedeSalvateConTotaliEsattiAncheDopoLaRevoca() throws Exception {
        UUID banco = dati.banco("Banco sintetico");
        UUID collega = dati.operatore("Collega sintetico", "ESTERNO_PAGATO_BANCO", "napoli", false);
        invia(operatore, "1", """
                {"ore":1,"costoOrarioLordo":1,"conteggi":{"minori":9223372036854775807,"famiglie":0}}
                """).andExpect(status().isCreated());
        invia(collega, "1", """
                {"ore":1,"costoOrarioLordo":1,"conteggi":{"minori":1}}
                """).andExpect(status().isCreated());
        invia(collega, "2", """
                {"ore":1,"costoOrarioLordo":1,"conteggi":{"minori":42,"persone":1}}
                """).andExpect(status().isCreated());
        dati.impostaStatoAccount(operatore, "REVOCATO");

        mvc.perform(riepilogo("1").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.numeroSchede").value(2))
                .andExpect(jsonPath("$.conteggi.minori").isString())
                .andExpect(jsonPath("$.conteggi.minori").value("9223372036854775808"))
                .andExpect(jsonPath("$.conteggi.famiglie").isString())
                .andExpect(jsonPath("$.conteggi.famiglie").value("0"))
                .andExpect(jsonPath("$.conteggi.persone").doesNotHaveJsonPath());
        mvc.perform(get(PERCORSO + "/ricevute").param("anno", "2025").param("trimestre", "1")
                        .with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi.length()").value(2))
                .andExpect(jsonPath("$.totale").value(2));
    }

    @Test
    void elencaLeSchedePersonaliAPagineDallaPiuRecenteConGliAnniDelFiltro() throws Exception {
        UUID collega = dati.operatore("Collega sintetico", "INTERNO_BANCO", "napoli", false);
        UUID del2024 = inviata(operatore, "2024", "4", "2025-01-10T09:00:00Z");
        UUID primo2025 = inviata(operatore, "2025", "1", "2025-04-10T09:00:00Z");
        UUID secondo2025 = inviata(operatore, "2025", "2", "2025-07-10T09:00:00Z");
        inviata(collega, "2025", "3", "2025-10-10T09:00:00Z");

        mie(operatore).param("dimensione", "2").perform()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[*].id", contains(secondo2025.toString(), primo2025.toString())))
                .andExpect(jsonPath("$.totale").value(3))
                .andExpect(jsonPath("$.anni", contains(2025, 2024)));
        mie(operatore).param("dimensione", "2").param("pagina", "1").perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(del2024.toString())))
                .andExpect(jsonPath("$.pagina").value(1));
        mie(operatore).param("anno", "2024").perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(del2024.toString())))
                .andExpect(jsonPath("$.anni", contains(2025, 2024)));
        mie(operatore).param("testo", primo2025.toString().substring(0, 8).toUpperCase()).perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(primo2025.toString())));
        mie(collega).perform().andExpect(jsonPath("$.totale").value(1)).andExpect(jsonPath("$.anni", contains(2025)));
        mie(operatore).param("anno", "10000").param("pagina", "-1").perform()
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.anno").value("Valore non valido"))
                .andExpect(jsonPath("$.campi.pagina").isString());
    }

    @Test
    void cercaLeSchedeRicevuteDelPeriodoPerNomeDellOperatoreSuTutteLePagine() throws Exception {
        UUID banco = dati.banco("Banco sintetico");
        UUID rossi = dati.operatore("Anna Rossi", "INTERNO_BANCO", "napoli", false);
        UUID bianchi = dati.operatore("Luca Bianchi", "ESTERNO_PAGATO_BANCO", "napoli", false);
        UUID diOperatore = inviata(operatore, "2025", "1", "2025-04-01T09:00:00Z");
        UUID diRossi = inviata(rossi, "2025", "1", "2025-04-02T09:00:00Z");
        UUID diBianchi = inviata(bianchi, "2025", "1", "2025-04-03T09:00:00Z");
        inviata(rossi, "2025", "2", "2025-07-02T09:00:00Z");

        ricevute(banco).param("dimensione", "2").param("pagina", "1").perform()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elementi[*].id", contains(diBianchi.toString())))
                .andExpect(jsonPath("$.totale").value(3));
        ricevute(banco).param("testo", "ROSSI").perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(diRossi.toString())))
                .andExpect(jsonPath("$.totale").value(1));
        ricevute(banco).param("testo", diOperatore.toString()).perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(diOperatore.toString())));
        ricevute(banco).param("testo", "nessuno così").perform().andExpect(jsonPath("$.totale").value(0));
        ricevute(banco).param("dimensione", "101").perform()
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.dimensione").isString());
        ricevute(operatore).perform().andExpect(status().isForbidden());
    }

    @Test
    void cercaLeSchedeRicevutePerPiuParoleEDaINominativiDeiSoliOperatoriDellaPagina() throws Exception {
        UUID banco = dati.banco("Banco sintetico");
        UUID giulia = dati.operatore("Giulia Róssi", "INTERNO_BANCO", "napoli", false);
        UUID omonima = dati.operatore("GIULIA RÓSSI", "ESTERNO_PAGATO_BANCO", "napoli", false);
        UUID diOperatore = inviata(operatore, "2025", "1", "2025-04-01T09:00:00Z");
        UUID diGiulia = inviata(giulia, "2025", "1", "2025-04-02T09:00:00Z");
        UUID diOmonima = inviata(omonima, "2025", "1", "2025-04-03T09:00:00Z");
        dati.impostaStatoAccount(omonima, "REVOCATO");

        ricevute(banco).param("testo", "rossi GIULIA").perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(diGiulia.toString(), diOmonima.toString())))
                .andExpect(jsonPath("$.totale").value(2))
                .andExpect(jsonPath("$.operatori.length()").value(2))
                .andExpect(jsonPath("$.operatori['" + giulia + "'].nome").value("Giulia Róssi"))
                .andExpect(jsonPath("$.operatori['" + giulia + "'].riferimento").value("INTERNO_BANCO"))
                .andExpect(jsonPath("$.operatori['" + giulia + "'].stato").value("ATTIVO"))
                .andExpect(jsonPath("$.operatori['" + giulia + "'].omonimo").value(true))
                .andExpect(jsonPath("$.operatori['" + omonima + "'].stato").value("REVOCATO"));
        ricevute(banco).param("testo", "róssi 1º trimestre").perform().andExpect(jsonPath("$.totale").value(2));
        ricevute(banco).param("testo", "rossi " + diGiulia.toString().substring(0, 8)).perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(diGiulia.toString())));
        ricevute(banco).param("testo", "rossi napoli").perform().andExpect(jsonPath("$.totale").value(0));
        ricevute(banco).param("testo", "ross% giulia").perform().andExpect(jsonPath("$.totale").value(0));
        ricevute(banco).param("dimensione", "1").perform()
                .andExpect(jsonPath("$.elementi[*].id", contains(diOperatore.toString())))
                .andExpect(jsonPath("$.operatori.length()").value(1))
                .andExpect(jsonPath("$.operatori['" + operatore + "'].omonimo").value(false));
        mie(giulia).param("testo", "2025 1º").perform().andExpect(jsonPath("$.totale").value(1));
        mie(giulia).param("testo", "2025 2024").perform().andExpect(jsonPath("$.totale").value(0));
        ricevute(banco).param("testo", "a b c d e f g h i l m").perform()
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.testo").value("Cerca al massimo 10 parole"));
    }

    @Test
    void esponeIlRiepilogoVuotoAttraversoIlContrattoApplicativo() {
        UUID banco = dati.banco("Banco sintetico");

        var riepilogo = contesto.getBean(MonitoraggioApi.class)
                .riepilogaSchede(new IdentitaAutenticata(banco, RuoloUtente.BANCO), new Trimestre(2025, 4));

        assertThat(riepilogo.schede()).isEmpty();
        assertThat(riepilogo.conteggi()).isEmpty();
    }

    @Test
    void riservaIlRiepilogoAlBancoAutenticato() throws Exception {
        UUID opt = dati.opt("OPT sintetica", "napoli");

        mvc.perform(riepilogo("1")).andExpect(status().isUnauthorized());
        mvc.perform(riepilogo("1").with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isForbidden());
        mvc.perform(riepilogo("1").with(user(opt.toString()).roles("OPT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void richiedeUnPeriodoValidoPerIlRiepilogo() throws Exception {
        UUID banco = dati.banco("Banco sintetico");

        mvc.perform(get(RIEPILOGO).param("trimestre", "5").with(user(banco.toString()).roles("BANCO")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.anno").isString())
                .andExpect(jsonPath("$.campi.trimestre").isString());
    }

    @Test
    void conservaPrecisioneDiOreECostoOrarioERespigeValoriFuoriLimite() throws Exception {
        String percorso = invia(operatore, "1", """
                {"ore":1234567890123.123456,"costoOrarioLordo":9999999999999.999999,"conteggi":{}}
                """)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");

        String dettaglio = mvc.perform(get(percorso).with(user(operatore.toString()).roles("OPERATORE")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(dettaglio)
                .contains("\"ore\":1234567890123.123456")
                .contains("\"costoOrarioLordo\":9999999999999.999999");

        invia(operatore, "2", """
                {"ore":0,"costoOrarioLordo":0,"conteggi":{}}
                """).andExpect(status().isCreated());

        invia(operatore, "3", """
                {"ore":10000000000000,"costoOrarioLordo":1,"conteggi":{}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.ore").isString());

        invia(operatore, "3", """
                {"ore":1,"costoOrarioLordo":1.1234567,"conteggi":{}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.costoOrarioLordo").isString());

        invia(operatore, "3", """
                {"ore":-0.01,"costoOrarioLordo":1,"conteggi":{}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.ore").isString());
    }

    /** Scheda vuota inviata dal titolare nel periodo, con l'istante di invio indicato per un ordine certo. */
    private UUID inviata(UUID titolare, String anno, String trimestre, String inviataIl) throws Exception {
        String posizione = mvc.perform(post(PERCORSO).param("anno", anno).param("trimestre", trimestre)
                        .with(user(titolare.toString()).roles("OPERATORE")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ore\":1,\"costoOrarioLordo\":1,\"conteggi\":{}}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");
        UUID id = UUID.fromString(posizione.substring(posizione.lastIndexOf('/') + 1));
        jdbc.update("update monitoraggio_schede_operatore set inviata_il = ?::timestamptz where id = ?", inviataIl, id);
        return id;
    }

    private Lettura mie(UUID titolare) {
        return new Lettura(get(PERCORSO + "/mie").with(user(titolare.toString()).roles("OPERATORE")));
    }

    private Lettura ricevute(UUID attore) {
        String ruolo = attore.equals(operatore) ? "OPERATORE" : "BANCO";
        return new Lettura(get(PERCORSO + "/ricevute").param("anno", "2025").param("trimestre", "1")
                .with(user(attore.toString()).roles(ruolo)));
    }

    /** Lettura di un elenco a cui aggiungere i parametri prima di eseguirla. */
    private final class Lettura {
        private final MockHttpServletRequestBuilder richiesta;

        private Lettura(MockHttpServletRequestBuilder richiesta) {
            this.richiesta = richiesta;
        }

        Lettura param(String nome, String valore) {
            richiesta.param(nome, valore);
            return this;
        }

        ResultActions perform() throws Exception {
            return mvc.perform(richiesta);
        }
    }

    private static MockHttpServletRequestBuilder riepilogo(String trimestre) {
        return get(RIEPILOGO).param("anno", "2025").param("trimestre", trimestre);
    }

    private ResultActions invia(String campo, String valoreJson) throws Exception {
        return invia(operatore, "1", """
                {"%s":"%s","ore":1,"costoOrarioLordo":1,"conteggi":{}}
                """.formatted(campo, valoreJson));
    }

    private ResultActions invia(UUID titolare, String trimestre, String corpo) throws Exception {
        return mvc.perform(post(PERCORSO).param("anno", "2025").param("trimestre", trimestre)
                .with(user(titolare.toString()).roles("OPERATORE")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }
}
