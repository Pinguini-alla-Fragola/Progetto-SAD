package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;

/**
 * Centro notifiche (#383) su HTTP reale e PostgreSQL: catalogo, destinatari, esclusione di chi agisce, filtri,
 * stato di lettura per account e contatore delle richieste nuove del Banco.
 */
@IntegrazionePostgresql
@Tag("issue-383")
@DisplayName("#383 Centro notifiche: catalogo, destinatari, filtri e lettura su HTTP e PostgreSQL")
class CentroNotificheIntegrazioneTest {

    private static final String NOTIFICHE = "/api/notifiche";
    private static final String NON_LETTE = "/api/notifiche/non-lette";
    private static final String LETTURA = "/api/notifiche/{id}/lettura";
    private static final String LETTURA_TUTTE = "/api/notifiche/lettura";
    private static final String DESCRIZIONE_RISERVATA = "Descrizione riservata dell'assistito";
    private static final String TESTO_RISERVATO = "Testo riservato della comunicazione";
    private static final String SCHEDA_VALIDA = """
            {"nome":"Nome sintetico","cognome":"Cognome sintetico","qualifica":"Educatore",
             "ore":12.5,"costoOrarioLordo":20,"conteggi":{"minori":3,"famiglie":0}}
            """;
    private static final String IN_PRESENZA = """
            {"modalita":"IN_PRESENZA","dataOra":"2030-03-14T10:30:00+01:00","luogo":"Sede di prova, via Sintetica 1",
             "nomeReferente":"Referente","cognomeReferente":"Sintetico","telefonoReferente":"+39 081 000 0000"}
            """;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private long misuraId;
    private UUID banco;
    private UUID secondoBanco;
    private UUID titolare;
    private UUID erogatrice;
    private UUID secondaErogatrice;
    private UUID optEstranea;
    private UUID operatore;

    @BeforeEach
    void preparaAttori() {
        // Le schede legano gli operatori: vanno tolte prima degli account.
        jdbc.update("delete from monitoraggio_conteggi_scheda");
        jdbc.update("delete from monitoraggio_schede_operatore");
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();

        misuraId = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        secondoBanco = dati.banco("Secondo Banco");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatrice = optErogatrice("OPT erogatrice");
        secondaErogatrice = optErogatrice("OPT seconda erogatrice");
        optEstranea = dati.opt("OPT estranea", "napoli");
        operatore = dati.operatore("Operatore", "INTERNO_BANCO", "napoli", false);
    }

    // ------------------------------------------------------------------ catalogo e destinatari

    @Test
    @DisplayName("L'erogatore interpellato riceve la richiesta di disponibilità nella categoria Disponibilità")
    void richiestaDiDisponibilita() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta, erogatrice);

        List<Map<String, Object>> notifiche = notifiche(erogatrice, "");

        assertThat(notifiche).singleElement().satisfies(notifica -> {
            assertThat(notifica).containsEntry("tipo", "RICHIESTA_DISPONIBILITA")
                    .containsEntry("categoria", "DISPONIBILITA")
                    .containsEntry("richiestaId", richiesta.toString())
                    .containsEntry("contattoId", contatto.toString())
                    .containsEntry("comuneCodice", "napoli")
                    .containsEntry("lettaIl", null);
            assertThat(notifica.get("nomeMisura")).isNotNull();
        });
        assertThat(nonLette(erogatrice)).isEqualTo(1);
        assertThat(notifiche(banco, "")).as("chi interpella non riceve notifiche").isEmpty();
    }

    @ParameterizedTest(name = "risposta disponibile = {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("La risposta dell'erogatore raggiunge ogni account del Banco e nessun altro")
    void rispostaAlBanco(boolean disponibile) throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta, erogatrice);

        rispondi(erogatrice, contatto, disponibile);

        String tipo = disponibile ? "RISPOSTA_DISPONIBILE" : "RISPOSTA_NON_DISPONIBILE";
        for (UUID account : List.of(banco, secondoBanco)) {
            assertThat(notifiche(account, "")).singleElement().satisfies(notifica -> {
                assertThat(notifica).containsEntry("tipo", tipo)
                        .containsEntry("categoria", "DISPONIBILITA")
                        .containsEntry("richiestaId", richiesta.toString())
                        .containsEntry("contattoId", null)
                        .containsEntry("comuneCodice", "napoli");
                assertThat(notifica.get("nomeMisura")).isNotNull();
            });
        }
        assertThat(tipi(erogatrice)).containsExactly("RICHIESTA_DISPONIBILITA");
        assertThat(tipi(titolare)).isEmpty();
        assertThat(tipi(optEstranea)).isEmpty();
    }

    @Test
    @DisplayName("Il rifiuto raggiunge la sola OPT richiedente: né il Banco che rifiuta né l'erogatore assegnato")
    void rifiutoAllaOptRichiedente() throws Exception {
        UUID richiesta = richiestaInProgrammazione(erogatrice);

        come(banco).post("/api/richieste/{id}/rifiuta", null, richiesta).andExpect(status().isOk());

        assertThat(notifiche(titolare, "")).singleElement().satisfies(notifica -> assertThat(notifica)
                .containsEntry("tipo", "RICHIESTA_RIFIUTATA")
                .containsEntry("categoria", "RICHIESTE")
                .containsEntry("richiestaId", richiesta.toString()));
        assertThat(tipi(banco, "categoria=richieste")).isEmpty();
        assertThat(tipi(secondoBanco, "categoria=richieste")).isEmpty();
        assertThat(tipi(erogatrice)).containsExactly("RICHIESTA_DISPONIBILITA");
    }

    @Test
    @DisplayName("L'accordo confermato raggiunge OPT richiedente ed erogatore assegnato, una volta ciascuno")
    void accordoATitolareEdErogatore() throws Exception {
        UUID richiesta = richiestaInProgrammazione(erogatrice);

        come(banco).post("/api/richieste/{id}/conferma", IN_PRESENZA, richiesta).andExpect(status().isOk());

        assertThat(tipi(titolare)).containsExactly("ACCORDO_CONFERMATO");
        assertThat(tipi(erogatrice)).containsExactly("ACCORDO_CONFERMATO", "RICHIESTA_DISPONIBILITA");
        assertThat(tipi(banco)).containsExactly("RISPOSTA_DISPONIBILE");
        assertThat(tipi(secondaErogatrice)).isEmpty();
    }

    @Test
    @DisplayName("L'annullamento della OPT raggiunge Banco ed erogatore assegnato, non chi annulla")
    void annullamentoSenzaChiAnnulla() throws Exception {
        UUID richiesta = richiestaInProgrammazione(erogatrice);

        come(titolare).post("/api/richieste/{id}/annullamento", "{\"motivo\":\"Motivo sintetico\"}", richiesta)
                .andExpect(status().isOk());

        for (UUID account : List.of(banco, secondoBanco, erogatrice)) {
            assertThat(tipi(account, "categoria=richieste")).as("notifiche di %s", account)
                    .containsExactly("RICHIESTA_ANNULLATA");
        }
        assertThat(tipi(titolare)).isEmpty();
    }

    @Test
    @DisplayName("Comunicazione e promemoria raggiungono i soli destinatari, senza testo; la conferma vale come lettura")
    void comunicazioniAiDestinatari() throws Exception {
        UUID comunicazione = inviaComunicazione("GRUPPO_OPT", titolare, "COMUNICAZIONE");
        UUID promemoria = inviaComunicazione("GRUPPO_OPERATORI", operatore, "PROMEMORIA");

        assertThat(notifiche(titolare, "categoria=comunicazioni")).singleElement().satisfies(notifica -> assertThat(
                notifica).containsEntry("tipo", "COMUNICAZIONE_RICEVUTA")
                .containsEntry("comunicazioneId", comunicazione.toString())
                .containsEntry("richiestaId", null));
        assertThat(notifiche(operatore, "")).singleElement().satisfies(notifica -> assertThat(notifica)
                .containsEntry("tipo", "PROMEMORIA_RICEVUTO")
                .containsEntry("comunicazioneId", promemoria.toString()));
        assertThat(come(titolare).get(NOTIFICHE).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain(TESTO_RISERVATO).doesNotContain("Oggetto sintetico");
        assertThat(tipi(optEstranea)).isEmpty();
        assertThat(tipi(banco)).as("il Banco che invia non riceve notifiche").isEmpty();

        come(titolare).post("/api/comunicazioni/{id}/ricezione", null, comunicazione).andExpect(status().isOk());

        assertThat(nonLette(titolare)).isZero();
        assertThat(notifiche(titolare, "").get(0).get("lettaIl")).isNotNull();
    }

    @Test
    @DisplayName("Schede del trimestre: nessuna notifica per la singola scheda, una sola al Banco a trimestre completo")
    void schedeCompleteUnaVolta() throws Exception {
        UUID secondoOperatore = dati.operatore("Secondo operatore", "INTERNO_BANCO", "napoli", false);

        inviaScheda(operatore);
        assertThat(tipi(banco, "categoria=monitoraggio")).as("manca ancora una scheda").isEmpty();

        inviaScheda(secondoOperatore);

        for (UUID account : List.of(banco, secondoBanco)) {
            assertThat(notifiche(account, "categoria=monitoraggio")).singleElement().satisfies(notifica -> assertThat(
                    notifica).containsEntry("tipo", "SCHEDE_TRIMESTRE_COMPLETE")
                    .containsEntry("anno", 2024)
                    .containsEntry("trimestre", 4)
                    .containsEntry("richiestaId", null));
        }
        assertThat(tipi(operatore)).isEmpty();

        UUID terzoOperatore = dati.operatore("Terzo operatore", "INTERNO_BANCO", "napoli", false);
        inviaScheda(terzoOperatore);
        assertThat(tipi(banco, "categoria=monitoraggio")).as("una sola notifica per trimestre").hasSize(1);
    }

    @Test
    @DisplayName("La risposta dopo il ritiro del contatto resta un'informazione del contatto, non una notifica")
    void rispostaTardivaNonNotificata() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta, erogatrice);
        come(banco).post("/api/richieste/{id}/contatti/{contatto}/ritiro", null, richiesta, contatto)
                .andExpect(status().isOk());
        List<String> primaDellaRisposta = tipi(erogatrice);

        come(erogatrice).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto);

        assertThat(tipi(erogatrice)).isEqualTo(primaDellaRisposta).doesNotContain("RISPOSTA_TARDIVA");
        assertThat(tipi(banco)).doesNotContain("RISPOSTA_DISPONIBILE", "RISPOSTA_TARDIVA");
    }

    // ------------------------------------------------------------------ elenco, filtri e lettura

    @Test
    @DisplayName("Elenco dalla più recente, filtri per categoria e non lette, lettura per account")
    void elencoFiltriELettura() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        rispondi(erogatrice, interpella(richiesta, erogatrice), false);
        rispondi(secondaErogatrice, interpella(richiesta, secondaErogatrice), true);
        inviaScheda(operatore);

        List<Map<String, Object>> tutte = notifiche(banco, "");
        assertThat(tutte).hasSize(3);
        assertThat(tutte).extracting(n -> Instant.parse((String) n.get("registrataIl")))
                .isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(tipi(banco, "categoria=monitoraggio")).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");
        assertThat(tipi(banco, "categoria=disponibilita"))
                .containsExactly("RISPOSTA_DISPONIBILE", "RISPOSTA_NON_DISPONIBILE");
        assertThat(tipi(banco, "categoria=richieste")).isEmpty();

        String prima = (String) tutte.get(2).get("id");
        come(banco).post(LETTURA, null, prima).andExpect(status().isNoContent());
        String lettaIl = (String) notifica(banco, prima).get("lettaIl");
        come(banco).post(LETTURA, null, prima).andExpect(status().isNoContent());

        assertThat(lettaIl).isNotNull();
        assertThat(notifica(banco, prima).get("lettaIl")).as("rileggere non cambia l'istante").isEqualTo(lettaIl);
        assertThat(nonLette(banco)).isEqualTo(2);
        assertThat(notifiche(banco, "nonLette=true")).extracting(n -> n.get("id")).doesNotContain(prima);
        assertThat(nonLette(secondoBanco)).as("la lettura vale solo per chi legge").isEqualTo(3);

        come(banco).post(LETTURA_TUTTE + "?categoria=disponibilita", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.lette").value(1));
        assertThat(tipi(banco, "nonLette=true")).containsExactly("SCHEDE_TRIMESTRE_COMPLETE");

        come(banco).post(LETTURA_TUTTE, null).andExpect(jsonPath("$.lette").value(1));
        assertThat(nonLette(banco)).isZero();
    }

    @Test
    @DisplayName("«Segna tutte come lette» non tocca le notifiche arrivate dopo l'istante mostrato")
    void segnaTutteFinoAllIstanteMostrato() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        rispondi(erogatrice, interpella(richiesta, erogatrice), true);
        String mostrata = (String) notifiche(banco, "").get(0).get("registrataIl");
        rispondi(secondaErogatrice, interpella(richiesta, secondaErogatrice), false);

        come(banco).post(LETTURA_TUTTE + "?fino=" + mostrata, null).andExpect(jsonPath("$.lette").value(1));

        assertThat(tipi(banco, "nonLette=true")).containsExactly("RISPOSTA_NON_DISPONIBILE");
    }

    @Test
    @DisplayName("Le notifiche di un altro account non si leggono né si segnano: 404 e nessuna modifica")
    void notificheDiAltriAccount() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        rispondi(erogatrice, interpella(richiesta, erogatrice), true);
        String delBanco = (String) notifiche(banco, "").get(0).get("id");

        come(titolare).post(LETTURA, null, delBanco)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.messaggio").value("Notifica non trovata"));
        come(erogatrice).post(LETTURA, null, UUID.randomUUID()).andExpect(status().isNotFound());
        come(titolare).post(LETTURA_TUTTE, null).andExpect(jsonPath("$.lette").value(0));

        assertThat(nonLette(banco)).isEqualTo(1);
        assertThat(notifiche(titolare, "")).extracting(n -> n.get("id")).doesNotContain(delBanco);
    }

    @ParameterizedTest(name = "parametro non valido: {0}")
    @ValueSource(strings = {"categoria=avvisi", "nonLette=forse", "dimensione=0", "pagina=-1"})
    @DisplayName("Un parametro dell'elenco non valido riceve 400")
    void parametriNonValidi(String parametro) throws Exception {
        come(banco).get(NOTIFICHE + "?" + parametro).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Un istante o una categoria non validi in «Segna tutte» ricevono 400 e non segnano nulla")
    void segnaTutteNonValido() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        rispondi(erogatrice, interpella(richiesta, erogatrice), true);

        come(banco).post(LETTURA_TUTTE + "?fino=ieri", null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.fino").exists());
        come(banco).post(LETTURA_TUTTE + "?categoria=tutte", null).andExpect(status().isBadRequest());

        assertThat(nonLette(banco)).isEqualTo(1);
    }

    @Test
    @DisplayName("Senza sessione elenco e lettura ricevono 401; senza token CSRF la lettura riceve 403")
    void accessiNonAutenticati() throws Exception {
        mvc.perform(get(NOTIFICHE)).andExpect(status().isUnauthorized());
        mvc.perform(get(NON_LETTE)).andExpect(status().isUnauthorized());
        mvc.perform(post(LETTURA_TUTTE)).andExpect(status().isUnauthorized());
        mvc.perform(post(LETTURA_TUTTE).with(user(banco.toString()).roles("BANCO"))).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ contatore del Banco

    @Test
    @DisplayName("Il Banco legge il numero delle richieste nuove; gli altri ruoli ricevono 403")
    void richiesteNuoveDelBanco() throws Exception {
        invia();
        inviaEPrendiInCarico();

        come(banco).get("/api/richieste/coda/nuove")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nuove").value(1));
        come(titolare).get("/api/richieste/coda/nuove").andExpect(status().isForbidden());
        come(operatore).get("/api/richieste/coda/nuove").andExpect(status().isForbidden());
        assertThat(tipi(banco)).as("le richieste nuove non sono notifiche").isEmpty();
    }

    // ------------------------------------------------------------------ supporto

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private UUID optErogatrice(String nome) {
        UUID opt = dati.opt(nome, "napoli");
        dati.offerta(opt, misuraId);
        return opt;
    }

    private UUID invia() throws Exception {
        String invio = """
                {"misuraId": %d, "tipoDestinatario": "PERSONA", "comuneCodice": "napoli", "description": "%s"}
                """.formatted(misuraId, DESCRIZIONE_RISERVATA);
        String creata = testo(come(titolare).post("/api/richieste", invio).andExpect(status().isCreated()));
        return UUID.fromString(JsonPath.read(creata, "$.id"));
    }

    private UUID inviaEPrendiInCarico() throws Exception {
        UUID id = invia();
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, id).andExpect(status().isOk());
        return id;
    }

    private UUID interpella(UUID richiesta, UUID erogatore) throws Exception {
        String corpo = "{\"erogatoreId\": \"" + erogatore + "\", \"ambito\": \"STESSO_COMUNE\"}";
        String creato = testo(come(banco).post("/api/richieste/{id}/contatti", corpo, richiesta)
                .andExpect(status().isCreated()));
        return UUID.fromString(JsonPath.read(creato, "$.id"));
    }

    private void rispondi(UUID erogatore, UUID contatto, boolean disponibile) throws Exception {
        come(erogatore).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": " + disponibile + "}",
                contatto).andExpect(status().isOk());
    }

    private UUID richiestaInProgrammazione(UUID erogatore) throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta, erogatore);
        rispondi(erogatore, contatto, true);
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto).andExpect(status().isOk());
        return richiesta;
    }

    private UUID inviaComunicazione(String tipo, UUID destinatario, String genere) throws Exception {
        String json = """
                {"titolo": "Oggetto sintetico", "contenuto": "%s", "destinatariTipo": "%s", "gruppo": ["%s"],
                 "genere": "%s"}
                """.formatted(TESTO_RISERVATO, tipo, destinatario, genere);
        String corpo = testo(come(banco).post("/api/comunicazioni", json).andExpect(status().isCreated()));
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    private void inviaScheda(UUID operatoreId) throws Exception {
        come(operatoreId).post("/api/monitoraggio/schede-operatore?anno=2024&trimestre=4", SCHEDA_VALIDA)
                .andExpect(status().isCreated());
    }

    private List<Map<String, Object>> notifiche(UUID account, String parametri) throws Exception {
        String percorso = parametri.isEmpty() ? NOTIFICHE : NOTIFICHE + "?" + parametri;
        return JsonPath.read(testo(come(account).get(percorso).andExpect(status().isOk())), "$.elementi");
    }

    private Map<String, Object> notifica(UUID account, String id) throws Exception {
        return notifiche(account, "").stream().filter(n -> id.equals(n.get("id"))).findFirst().orElseThrow();
    }

    private List<String> tipi(UUID account) throws Exception {
        return tipi(account, "");
    }

    private List<String> tipi(UUID account, String parametri) throws Exception {
        return notifiche(account, parametri).stream().map(n -> (String) n.get("tipo"))
                .sorted().collect(Collectors.toList());
    }

    private long nonLette(UUID account) throws Exception {
        Number valore = JsonPath.read(testo(come(account).get(NON_LETTE).andExpect(status().isOk())), "$.nonLette");
        return valore.longValue();
    }

    private static String testo(ResultActions esito) throws Exception {
        return esito.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
