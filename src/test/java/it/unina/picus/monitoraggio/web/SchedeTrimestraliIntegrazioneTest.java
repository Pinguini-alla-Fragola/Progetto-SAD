package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import it.unina.picus.monitoraggio.CalendarioMonitoraggioDiProva;
import it.unina.picus.monitoraggio.interno.applicazione.FileScaricabile;
import it.unina.picus.monitoraggio.interno.dominio.FigureDiProva;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * #363-#366 · La scheda trimestrale sul modello del committente, via HTTP e su PostgreSQL: modulo, invio e rettifica di
 * operatori e OPT, quadro del trimestre del Banco e download in Excel. Gli accessi negati non restituiscono dati.
 *
 * <p>Il calendario del monitoraggio parte da agosto 2026: il secondo trimestre 2026 è l'ultimo concluso, il solo che si
 * invia per la prima volta; il primo del 2099 non è ancora concluso.</p>
 */
@IntegrazionePostgresql
@Import(CalendarioMonitoraggioDiProva.Configurazione.class)
@DisplayName("#363-#366 Scheda trimestrale di operatori e OPT e quadro del Banco")
class SchedeTrimestraliIntegrazioneTest {

    private static final String SCHEDE = "/api/monitoraggio/schede";
    private static final String ANNI = "/api/monitoraggio/trimestri";
    private static final String TRIMESTRE = ANNI + "/2026/2";
    private static final String CODICE_FISCALE = "SPSMRC85M01F839K";
    private static final String ATTIVITA = """
            "attivita":{"nuclei":{"incontrati":%d,"serviziPubblici":9,"serviziPrivati":3},
            "destinatari":{"donne":31,"uomini":27},"eta":{"minori":12,"da18a29":9,"da30a64":29,"da65":8},
            "diCui":{"disabilita":4,"paesiTerzi":6,"stranieriMinoranze":9,"senzaDimora":2}}""";
    private static final String ATTIVITA_OPT = """
            {"attivita":{"nuclei":{"incontrati":10,"serviziPubblici":2,"serviziPrivati":1},
            "destinatari":{"donne":5,"uomini":4},"eta":{"minori":2,"da18a29":3,"da30a64":4,"da65":0},
            "diCui":{"disabilita":1,"paesiTerzi":1,"stranieriMinoranze":1,"senzaDimora":1}}}""";
    private static final String INQUADRAMENTO = """
            "inquadramento":{"luogoNascita":"Napoli","dataNascita":"1985-08-01",
            "contratto":"PART_TIME_INDETERMINATO","livello":"D1","costoOrario":18.4},
            "figure":[{"figura":"%s","ore":126.5}]""".formatted(FigureDiProva.ASSISTENTE_SOCIALE);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CalendarioMonitoraggioDiProva calendario;

    private DatiSintetici dati;
    private UUID banco;
    private UUID marco;
    private UUID anna;
    private UUID optA;
    private UUID optB;

    @BeforeEach
    void prepara() {
        calendario.dopo(2026, 2);
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco monitoraggio");
        marco = dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false);
        anna = dati.operatore("Anna Russo", "ESTERNO_PAGATO_BANCO", "napoli", false);
        jdbc.update("update utenze_profili_operatore set codice_fiscale = ? where account_id = ?", CODICE_FISCALE, marco);
        optA = dati.opt("OPT Aurora", "napoli");
        optB = dati.opt("OPT Borea", "napoli");
    }

    @AfterEach
    void ripristina() {
        calendario.ripristina();
        jdbc.update("delete from registro_operazioni where account_id in (?, ?, ?, ?, ?)", banco, marco, anna, optA, optB);
        dati.svuota();
    }

    @Test
    @DisplayName("L'operatore apre il modulo con la sua anagrafica, invia la scheda e la ritrova; il trimestre dopo "
            + "riparte dal suo inquadramento")
    void operatoreInviaLaScheda() throws Exception {
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("OPERATORE"))
                .andExpect(jsonPath("$.trimestre.anno").value(2026))
                .andExpect(jsonPath("$.trimestre.numero").value(2))
                .andExpect(jsonPath("$.ultimoConcluso.anno").value(2026))
                .andExpect(jsonPath("$.ultimoConcluso.numero").value(2))
                .andExpect(jsonPath("$.inviati").isEmpty())
                .andExpect(jsonPath("$.anagrafica.nome").value("Marco"))
                .andExpect(jsonPath("$.anagrafica.cognome").value("Esposito"))
                .andExpect(jsonPath("$.anagrafica.codiceFiscale").value(CODICE_FISCALE))
                .andExpect(jsonPath("$.inquadramento").value(nullValue()))
                .andExpect(jsonPath("$.figure.length()").value(3))
                .andExpect(jsonPath("$.figure[0].id").value(FigureDiProva.ASSISTENTE_SOCIALE.toString()))
                .andExpect(jsonPath("$.figure[0].nome").value("Assistente sociale"))
                .andExpect(jsonPath("$.figure[2].nome").value("Mediatore socio culturale"))
                .andExpect(jsonPath("$.figure[2].attiva").value(true))
                .andExpect(jsonPath("$.inviata").value(nullValue()))
                .andExpect(jsonPath("$.rettifica.stato").value("CHIUSA"))
                .andExpect(jsonPath("$.rettifica.aperta").value(false));

        UUID id = invia(marco, 2026, 2, schedaOperatore(24));
        come(marco, get(SCHEDE + "/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(1))
                .andExpect(jsonPath("$.rettificataIl").value(nullValue()))
                .andExpect(jsonPath("$.ore").value(126.5))
                .andExpect(jsonPath("$.figure.length()").value(1))
                .andExpect(jsonPath("$.figure[0].figura").value(FigureDiProva.ASSISTENTE_SOCIALE.toString()))
                .andExpect(jsonPath("$.figure[0].nome").value("Assistente sociale"))
                .andExpect(jsonPath("$.figure[0].ore").value(126.5))
                .andExpect(jsonPath("$.inquadramento.tipologia").doesNotExist())
                .andExpect(jsonPath("$.inquadramento.costoOrario").value(18.4))
                .andExpect(jsonPath("$.attivita.eta.da65").value(8))
                .andExpect(jsonPath("$.anagrafica.cognome").value("Esposito"));
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(jsonPath("$.inviata.id").value(id.toString()))
                .andExpect(jsonPath("$.inviati.length()").value(1))
                .andExpect(jsonPath("$.inviati[0].anno").value(2026))
                .andExpect(jsonPath("$.inviati[0].numero").value(2));
        come(marco, get(SCHEDE + "/mie"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].id").value(id.toString()))
                .andExpect(jsonPath("$.anni[0]").value(2026));
        come(marco, get(SCHEDE + "/mie").param("anno", "2026"))
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].id").value(id.toString()));
        come(marco, get(SCHEDE + "/mie").param("anno", "2025"))
                .andExpect(jsonPath("$.totale").value(0))
                .andExpect(jsonPath("$.elementi").isEmpty());

        calendario.dopo(2026, 3);
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "3"))
                .andExpect(jsonPath("$.inviata").value(nullValue()))
                .andExpect(jsonPath("$.inquadramento.luogoNascita").value("Napoli"))
                .andExpect(jsonPath("$.inquadramento.contratto").value("PART_TIME_INDETERMINATO"));
    }

    @Test
    @DisplayName("Una sola scheda per trimestre, solo per trimestri conclusi, e con anno e trimestre indicati")
    void trimestreDellaScheda() throws Exception {
        invia(marco, 2026, 2, schedaOperatore(24));

        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), schedaOperatore(25)))
                .andExpect(status().isConflict());
        come(marco, json(post(SCHEDE).param("anno", "2099").param("trimestre", "1"), schedaOperatore(25)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestre").value("Scegli un trimestre già concluso."));
        come(marco, json(post(SCHEDE), schedaOperatore(25)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.anno").isString())
                .andExpect(jsonPath("$.campi.trimestre").isString());
        come(marco, get(SCHEDE + "/modulo").param("anno", "2099").param("trimestre", "1"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Un trimestre precedente all'ultimo concluso non si compila: niente modulo né invio se non è stato "
            + "inviato, mentre quello già inviato si riapre")
    void trimestrePrecedenteNonSiCompila() throws Exception {
        String nonCompilabile = "Si compila solo il trimestre appena concluso: i trimestri precedenti si inviano solo "
                + "mentre il Banco tiene aperte le rettifiche.";
        UUID inviata = invia(marco, 2026, 2, schedaOperatore(24));
        calendario.dopo(2026, 3);

        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "1"), schedaOperatore(25)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestre").value(nonCompilabile));
        come(optA, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), ATTIVITA_OPT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestre").value(nonCompilabile));
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestre").value(nonCompilabile));
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inviata.id").value(inviata.toString()))
                .andExpect(jsonPath("$.ultimoConcluso.numero").value(3));
        come(marco, get(SCHEDE + "/modulo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trimestre.numero").value(3))
                .andExpect(jsonPath("$.inviati[0].numero").value(2));
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Con le rettifiche aperte per il suo tipo di scheda si recupera un trimestre passato rimasto senza "
            + "scheda; il trimestre in corso resta chiuso")
    void trimestrePassatoSiRecuperaConLeRettificheAperte() throws Exception {
        calendario.dopo(2026, 3);
        apriRettifiche("/api/monitoraggio/configurazione-schede");

        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inviata").doesNotExist())
                .andExpect(jsonPath("$.rettifica.aperta").value(true))
                .andExpect(jsonPath("$.primo.anno").value(Trimestre.ANNO_MINIMO));
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "1"), schedaOperatore(24)))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select anno * 10 + trimestre from monitoraggio_schede", Integer.class))
                .isEqualTo(20261);
        come(optA, json(post(SCHEDE).param("anno", "2026").param("trimestre", "1"), ATTIVITA_OPT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.trimestre").isString());
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "4"), schedaOperatore(24)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Gli errori arrivano sui campi: quadrature, numeri mancanti, campi sconosciuti e decimali al posto "
            + "di interi")
    void erroriSuiCampi() throws Exception {
        String sbagliata = schedaOperatore(24).replace("\"da65\":8", "\"da65\":7").replace("\"senzaDimora\":2",
                "\"senzaDimora\":200");
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), sbagliata))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['attivita.eta']")
                        .value("Le fasce d'età fanno 57: devono fare 58, come donne più uomini."))
                .andExpect(jsonPath("$.campi['attivita.diCui.senzaDimora']").isString());
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), "{" + INQUADRAMENTO + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['attivita.nuclei.incontrati']").value("Indica un numero, anche 0."));
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"),
                "{\"firma\":\"Marco\"," + schedaOperatore(24).substring(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.scheda").isString());
        come(marco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"),
                schedaOperatore(24).replace("\"incontrati\":24", "\"incontrati\":2.5")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi['attivita.nuclei.incontrati']").value("Usa numeri interi, anche 0."));
        assertThat(jdbc.queryForObject("select count(*) from monitoraggio_schede", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Senza codice fiscale nel profilo l'operatore non invia: il Banco deve aggiungerlo")
    void operatoreSenzaCodiceFiscale() throws Exception {
        come(anna, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), schedaOperatore(24)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value("Il tuo profilo non ha il codice fiscale: chiedi al Banco di "
                        + "aggiungerlo, poi invia la scheda."));
    }

    @Test
    @DisplayName("Nome e cognome corretti nel profilo dell'operatore arrivano nella scheda così come sono salvati")
    void nomeECognomeDalProfilo() throws Exception {
        jdbc.update("update utenze_profili_operatore set nome = 'Marco Antonio', cognome = 'Esposito' "
                + "where account_id = ?", marco);

        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anagrafica.nome").value("Marco Antonio"))
                .andExpect(jsonPath("$.anagrafica.cognome").value("Esposito"));
        UUID id = invia(marco, 2026, 2, schedaOperatore(24));
        come(marco, get(SCHEDE + "/" + id))
                .andExpect(jsonPath("$.anagrafica.nome").value("Marco Antonio"));
    }

    @Test
    @DisplayName("L'OPT invia solo i conteggi: niente anagrafica, inquadramento né figure professionali")
    void optInviaIConteggi() throws Exception {
        come(optA, json(post(SCHEDE).param("anno", "2026").param("trimestre", "2"), schedaOperatore(24)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.inquadramento").isString())
                .andExpect(jsonPath("$.campi.figure").value("Le OPT non indicano figure professionali e ore."));

        come(optA, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(jsonPath("$.tipo").value("OPT"))
                .andExpect(jsonPath("$.figure").isEmpty())
                .andExpect(jsonPath("$.anagrafica").value(nullValue()));
        UUID id = invia(optA, 2026, 2, ATTIVITA_OPT);
        come(optA, get(SCHEDE + "/" + id))
                .andExpect(jsonPath("$.tipo").value("OPT"))
                .andExpect(jsonPath("$.anagrafica").value(nullValue()))
                .andExpect(jsonPath("$.ore").value(nullValue()))
                .andExpect(jsonPath("$.figure").isEmpty())
                .andExpect(jsonPath("$.attivita.destinatari.donne").value(5));
    }

    @Test
    @DisplayName("Chi non è titolare né Banco non legge una scheda; il Banco non compila; senza accesso 401")
    void accessi() throws Exception {
        UUID scheda = invia(marco, 2026, 2, schedaOperatore(24));

        come(banco, get(SCHEDE + "/" + scheda)).andExpect(status().isOk());
        come(banco, get(SCHEDE + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
        for (UUID estraneo : List.of(optA, anna)) {
            come(estraneo, get(SCHEDE + "/" + scheda)).andExpect(status().isForbidden())
                    .andExpect(content().string(""));
            come(estraneo, get(SCHEDE + "/" + scheda + "/excel")).andExpect(status().isForbidden());
            come(estraneo, get(TRIMESTRE)).andExpect(status().isForbidden());
            come(estraneo, get(TRIMESTRE + "/schede.zip")).andExpect(status().isForbidden());
        }
        come(optA, get(SCHEDE + "/" + UUID.randomUUID())).andExpect(status().isForbidden());
        come(banco, json(post(SCHEDE).param("anno", "2026").param("trimestre", "3"), ATTIVITA_OPT))
                .andExpect(status().isForbidden());
        come(banco, get(SCHEDE + "/modulo")).andExpect(status().isForbidden());
        mvc.perform(get(SCHEDE + "/modulo")).andExpect(status().isUnauthorized());
        mvc.perform(get(TRIMESTRE)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("La rettifica segue le regole del Banco per il tipo di scheda e parte dalla versione letta")
    void rettifica() throws Exception {
        UUID scheda = invia(marco, 2026, 2, schedaOperatore(24));
        UUID conteggi = invia(optA, 2026, 2, ATTIVITA_OPT);

        come(marco, json(put(SCHEDE + "/" + scheda).param("versione", "1"), schedaOperatore(30)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value("Il Banco ha chiuso le rettifiche: la scheda inviata resta "
                        + "com'era."));
        apriRettifiche("/api/monitoraggio/configurazione-schede");
        come(marco, get(SCHEDE + "/modulo").param("anno", "2026").param("trimestre", "2"))
                .andExpect(jsonPath("$.rettifica.aperta").value(true));

        come(marco, json(put(SCHEDE + "/" + scheda), schedaOperatore(30)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.versione").isString());
        come(anna, json(put(SCHEDE + "/" + scheda).param("versione", "1"), schedaOperatore(30)))
                .andExpect(status().isForbidden());
        come(banco, json(put(SCHEDE + "/" + scheda).param("versione", "1"), schedaOperatore(30)))
                .andExpect(status().isForbidden());
        come(marco, json(put(SCHEDE + "/" + scheda).param("versione", "1"), schedaOperatore(30)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versione").value(2))
                .andExpect(jsonPath("$.rettificataIl").isNotEmpty())
                .andExpect(jsonPath("$.attivita.nuclei.incontrati").value(30))
                .andExpect(jsonPath("$.anagrafica.codiceFiscale").value(CODICE_FISCALE));
        come(marco, json(put(SCHEDE + "/" + scheda).param("versione", "1"), schedaOperatore(31)))
                .andExpect(status().isConflict());

        come(optA, json(put(SCHEDE + "/" + conteggi).param("versione", "1"), ATTIVITA_OPT))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.messaggio").value(containsString("i conteggi inviati restano com'erano")));
        assertThat(jdbc.queryForObject("select nuclei_incontrati from monitoraggio_schede where id = ?", Integer.class,
                scheda)).isEqualTo(30);
    }

    @Test
    @DisplayName("Il Banco vede totali, avanzamento, ore e costo per figura e chi deve ancora inviare")
    void quadroDelBanco() throws Exception {
        invia(marco, 2026, 2, schedaOperatore(24));
        invia(optA, 2026, 2, ATTIVITA_OPT);

        come(banco, get(TRIMESTRE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operatori.ricevute").value(1))
                .andExpect(jsonPath("$.operatori.attese").value(2))
                .andExpect(jsonPath("$.operatori.voci.NUCLEI_INCONTRATI").value(24))
                .andExpect(jsonPath("$.operatori.voci.DONNE").value(31))
                .andExpect(jsonPath("$.opt.ricevute").value(1))
                .andExpect(jsonPath("$.opt.attese").value(2))
                .andExpect(jsonPath("$.opt.voci.DONNE").value(5))
                .andExpect(jsonPath("$.opt.voci.SENZA_DIMORA").value(1))
                .andExpect(jsonPath("$.figure.length()").value(3))
                .andExpect(jsonPath("$.figure[0].figura").value(FigureDiProva.ASSISTENTE_SOCIALE.toString()))
                .andExpect(jsonPath("$.figure[0].nome").value("Assistente sociale"))
                .andExpect(jsonPath("$.figure[0].schede").value(1))
                .andExpect(jsonPath("$.figure[0].ore").value(126.5))
                .andExpect(jsonPath("$.figure[0].costo").value(2327.6))
                .andExpect(jsonPath("$.figure[1].nome").value("Psicologo"))
                .andExpect(jsonPath("$.figure[1].schede").value(0))
                .andExpect(jsonPath("$.operatori.destinatari").value(58))
                .andExpect(jsonPath("$.opt.destinatari").value(9))
                .andExpect(jsonPath("$.complessive.schede").value(1))
                .andExpect(jsonPath("$.complessive.ore").value(126.5))
                .andExpect(jsonPath("$.complessive.costo").value(2327.6));

        come(banco, get(TRIMESTRE + "/invii"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(2))
                .andExpect(jsonPath("$.elementi[0].nome").value("Anna Russo"))
                .andExpect(jsonPath("$.elementi[0].schedaId").value(nullValue()))
                .andExpect(jsonPath("$.elementi[0].figure").isEmpty())
                .andExpect(jsonPath("$.elementi[0].riferimento").value("ESTERNO_PAGATO_BANCO"))
                .andExpect(jsonPath("$.elementi[1].id").value(marco.toString()))
                .andExpect(jsonPath("$.elementi[1].figure[0]").value("Assistente sociale"))
                .andExpect(jsonPath("$.elementi[1].schedaId").isNotEmpty());
        come(banco, get(TRIMESTRE + "/invii").param("tipo", "opt").param("stato", "mancanti"))
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].id").value(optB.toString()));
        come(banco, get(TRIMESTRE + "/invii").param("testo", "esposito"))
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].nome").value("Marco Esposito"));
        come(banco, get(TRIMESTRE + "/invii").param("tipo", "banco"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.tipo").isString());
        come(banco, get("/api/monitoraggio/trimestri/2026/5")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("#472 Il Banco legge gli anni con almeno una scheda, dal più recente, per scegliere il trimestre; "
            + "operatori e OPT no")
    void anniConSchede() throws Exception {
        Trimestre ultimo = new Trimestre(2026, 2);
        come(banco, get(ANNI)).andExpect(status().isOk()).andExpect(jsonPath("$.anni.length()").value(0))
                .andExpect(jsonPath("$.primo.anno").value(2000))
                .andExpect(jsonPath("$.primo.numero").value(1))
                .andExpect(jsonPath("$.ultimoConcluso.anno").value(ultimo.anno()))
                .andExpect(jsonPath("$.ultimoConcluso.numero").value(ultimo.numero()));

        invia(marco, 2025, 4, schedaOperatore(24));
        invia(optA, 2026, 2, ATTIVITA_OPT);
        invia(marco, 2026, 1, schedaOperatore(20));
        come(banco, get(ANNI))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anni.length()").value(2))
                .andExpect(jsonPath("$.anni[0]").value(2026))
                .andExpect(jsonPath("$.anni[1]").value(2025));

        come(marco, get(ANNI)).andExpect(status().isForbidden()).andExpect(content().string(""));
        come(optA, get(ANNI)).andExpect(status().isForbidden());
        mvc.perform(get(ANNI)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Il trimestre in corso non si consulta: quadro, invii e download rispondono 400 sul campo trimestre")
    void trimestreInCorsoRifiutato() throws Exception {
        calendario.ripristina();
        Trimestre inCorso = Trimestre.di(LocalDate.now(OraDiRoma.FUSO));
        String indirizzo = ANNI + "/" + inCorso.anno() + "/" + inCorso.numero();
        for (String percorso : List.of("", "/invii", "/totali.xlsx", "/schede.zip")) {
            come(banco, get(indirizzo + percorso))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.trimestre").value("Scegli un trimestre già concluso."));
        }
        come(marco, get(indirizzo)).andExpect(status().isForbidden()).andExpect(content().string(""));
    }

    @Test
    @DisplayName("Ogni scheda si scarica in Excel; il Banco scarica i totali e tutte le schede del trimestre in uno zip")
    void download() throws Exception {
        UUID scheda = invia(marco, 2026, 2, schedaOperatore(24));
        UUID conteggi = invia(optA, 2026, 2, ATTIVITA_OPT);

        byte[] excel = come(marco, get(SCHEDE + "/" + scheda + "/excel"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(FileScaricabile.XLSX))
                .andExpect(header().string("Content-Disposition", containsString("Scheda%20Marco%20Esposito%202026%20T2.xlsx")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(excel, 0, 2, StandardCharsets.US_ASCII)).isEqualTo("PK");
        come(optA, get(SCHEDE + "/" + conteggi + "/excel")).andExpect(status().isOk());
        come(banco, get(SCHEDE + "/" + conteggi + "/excel")).andExpect(status().isOk());
        come(banco, get(TRIMESTRE + "/totali.xlsx"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(FileScaricabile.XLSX))
                .andExpect(header().string("Content-Disposition", containsString("Totali%202026%20T2.xlsx")));

        byte[] zip = come(banco, get(TRIMESTRE + "/schede.zip"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(FileScaricabile.ZIP))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(vociZip(zip)).containsExactly("operatori/Marco Esposito.xlsx", "opt/OPT Aurora.xlsx");
    }

    /** Invia la scheda di un trimestre quando è l'ultimo concluso, poi riporta il calendario ad agosto 2026. */
    private UUID invia(UUID autore, int anno, int trimestre, String corpo) throws Exception {
        calendario.dopo(anno, trimestre);
        try {
            String risposta = come(autore, json(post(SCHEDE).param("anno", String.valueOf(anno))
                    .param("trimestre", String.valueOf(trimestre)), corpo))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", containsString(SCHEDE + "/")))
                    .andExpect(jsonPath("$.versione").value(1))
                    .andReturn().getResponse().getContentAsString();
            return UUID.fromString(JsonPath.read(risposta, "$.id"));
        } finally {
            calendario.dopo(2026, 2);
        }
    }

    private void apriRettifiche(String regole) throws Exception {
        String lette = come(banco, get(regole)).andReturn().getResponse().getContentAsString();
        Number revisione = JsonPath.read(lette, "$.versioneRecord");
        come(banco, json(put(regole), "{\"correzioniAbilitate\":true,\"scadenzaCorrezioni\":null,\"versioneRecord\":%d}"
                .formatted(revisione.longValue()))).andExpect(status().isOk());
    }

    private static List<String> vociZip(byte[] zip) throws Exception {
        List<String> nomi = new ArrayList<>();
        try (ZipInputStream lettore = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry voce = lettore.getNextEntry(); voce != null; voce = lettore.getNextEntry()) {
                nomi.add(voce.getName());
            }
        }
        return nomi;
    }

    private static String schedaOperatore(int incontrati) {
        return "{" + INQUADRAMENTO + "," + ATTIVITA.formatted(incontrati) + "}";
    }

    private ResultActions come(UUID attore, MockHttpServletRequestBuilder richiesta) throws Exception {
        String ruolo = attore.equals(banco) ? "BANCO" : attore.equals(optA) || attore.equals(optB) ? "OPT" : "OPERATORE";
        return mvc.perform(richiesta.with(user(attore.toString()).roles(ruolo)).with(csrf()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder richiesta, String corpo) {
        return richiesta.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }
}
