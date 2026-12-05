package it.unina.picus.catalogo.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.OraDiRoma;

@IntegrazionePostgresql
@DisplayName("#325 Fasce e ricorrenze delle misure OPT su HTTP e PostgreSQL")
class FasceOptIntegrazioneTest {

    private static final String FASCE = "/api/catalogo/offerte-opt/misure/{misuraId}/fasce";
    private static final String FASCIA = "/api/catalogo/offerte-opt/misure/{misuraId}/fasce/{fasciaId}";
    private static final String ELENCO = "/api/catalogo/offerte-opt/{optId}/fasce";
    private static final String OCCORRENZE = "/api/catalogo/offerte-opt/{optId}/occorrenze";
    private static final String FASCE_ACCORDO = "/api/richieste/{id}/fasce-accordo";
    private static final String CONFERMA = "/api/richieste/{id}/conferma";
    private static final String OFFERTA = "/api/catalogo/offerte-opt/misure/{misuraId}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private long m02;
    private UUID banco;
    private UUID optA;
    private UUID optB;
    private UUID titolare;
    private LocalDate lunedi;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        m02 = dati.misura("M02");
        banco = dati.banco("Banco fasce");
        optA = dati.opt("OPT alfa", "napoli");
        optB = dati.opt("OPT beta", "napoli");
        titolare = dati.opt("OPT titolare", "napoli");
        dati.offerta(optA, m01);
        dati.offerta(optB, m01);
        lunedi = LocalDate.now(OraDiRoma.FUSO).plusDays(7).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    @Nested
    @DisplayName("Gestione da parte della OPT")
    class Gestione {

        @Test
        @DisplayName("La OPT aggiunge, consulta, modifica e rimuove le proprie fasce")
        void cicloCompleto() throws Exception {
            String json = testo(aggiungi(optA, m01, settimanale("[\"VENERDI\", \"GIOVEDI\"]", "15:00", "17:00"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.misuraId").value(m01))
                    .andExpect(jsonPath("$.ricorrenza").value("SETTIMANALE"))
                    .andExpect(jsonPath("$.giorni[0]").value("GIOVEDI"))
                    .andExpect(jsonPath("$.giorni[1]").value("VENERDI"))
                    .andExpect(jsonPath("$.oraInizio").value("15:00"))
                    .andExpect(jsonPath("$.oraFine").value("17:00"))
                    .andExpect(jsonPath("$.modalita").value("IN_PRESENZA"))
                    .andExpect(jsonPath("$.dal").value(lunedi.toString()))
                    .andExpect(jsonPath("$.al").doesNotExist()));
            long id = ((Number) JsonPath.read(json, "$.id")).longValue();
            assertThat(jdbc.queryForObject("select giorni_settimana from catalogo_fasce_offerta where id = ?",
                    Integer.class, id)).isEqualTo(8 + 16);

            mvc.perform(get(ELENCO, optA).with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
            mvc.perform(get(ELENCO, optA).param("misuraId", String.valueOf(m01)).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));

            mvc.perform(put(FASCIA, m01, id).with(user(optA.toString()).roles("OPT")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(corpo("MENSILE", "null", "09:00", "12:30", "IN_PRESENZA", lunedi.plusMonths(3))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id))
                    .andExpect(jsonPath("$.giorni.length()").value(0))
                    .andExpect(jsonPath("$.al").value(lunedi.plusMonths(3).toString()));

            mvc.perform(delete(FASCIA, m01, id).with(user(optA.toString()).roles("OPT")).with(csrf()))
                    .andExpect(status().isNoContent()).andExpect(content().string(""));
            assertThat(righe(optA)).isZero();
        }

        @Test
        @DisplayName("Le occorrenze seguono la cadenza con lo scostamento di Roma")
        void occorrenze() throws Exception {
            aggiungi(optA, m01, settimanale("[\"LUNEDI\"]", "09:00", "12:00")).andExpect(status().isCreated());
            aggiungi(optA, m01, settimanale("[\"GIOVEDI\", \"VENERDI\"]", "15:00", "17:00"))
                    .andExpect(status().isCreated());

            String json = testo(mvc.perform(get(OCCORRENZE, optA).param("misuraId", String.valueOf(m01))
                            .param("dal", lunedi.toString()).param("al", lunedi.plusDays(6).toString())
                            .with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3)));
            List<String> inizi = JsonPath.read(json, "$[*].inizio");
            assertThat(inizi).extracting(inizio -> inizio.substring(0, 16)).containsExactly(
                    lunedi + "T09:00", lunedi.plusDays(3) + "T15:00", lunedi.plusDays(4) + "T15:00");
            assertThat(inizi.getFirst()).endsWith(lunedi.atStartOfDay(OraDiRoma.FUSO).getOffset().toString());
        }

        @Test
        @DisplayName("Un'altra OPT non vede né modifica le fasce di A; il Banco non le modifica")
        void titolarita() throws Exception {
            String json = testo(aggiungi(optA, m01, giornaliera()).andExpect(status().isCreated()));
            long id = ((Number) JsonPath.read(json, "$.id")).longValue();

            mvc.perform(get(ELENCO, optA).with(user(optB.toString()).roles("OPT")))
                    .andExpect(status().isForbidden()).andExpect(content().string(""));
            mvc.perform(get(OCCORRENZE, optA).param("misuraId", String.valueOf(m01))
                            .with(user(optB.toString()).roles("OPT")))
                    .andExpect(status().isForbidden());
            mvc.perform(put(FASCIA, m01, id).with(user(optB.toString()).roles("OPT")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(giornaliera()))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.messaggio").value("Fascia non trovata"));
            mvc.perform(delete(FASCIA, m01, id).with(user(optB.toString()).roles("OPT")).with(csrf()))
                    .andExpect(status().isNotFound());
            mvc.perform(post(FASCE, m01).with(user(banco.toString()).roles("BANCO")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(giornaliera()))
                    .andExpect(status().isForbidden());
            assertThat(righe(optA)).isOne();
            assertThat(righe(optB)).isZero();
        }

        @Test
        @DisplayName("Serve un'offerta corrente di una misura attiva")
        void offertaCorrente() throws Exception {
            aggiungi(optA, m02, giornaliera()).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.messaggio").value("Offerta corrente non trovata"));
            jdbc.update("update catalogo_misure set attiva = false where id = ?", m01);
            aggiungi(optA, m01, giornaliera()).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.misuraId").exists());
        }

        @Test
        @DisplayName("Il ritiro dell'offerta rimuove le fasce; la misura disattivata le nasconde")
        void ritiroEDisattivazione() throws Exception {
            aggiungi(optA, m01, giornaliera()).andExpect(status().isCreated());
            aggiungi(optB, m01, giornaliera()).andExpect(status().isCreated());

            jdbc.update("update catalogo_misure set attiva = false where id = ?", m01);
            mvc.perform(get(ELENCO, optB).with(user(optB.toString()).roles("OPT")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            assertThat(righe(optB)).isOne();
            jdbc.update("update catalogo_misure set attiva = true where id = ?", m01);

            mvc.perform(delete(OFFERTA, m01).with(user(optA.toString()).roles("OPT")).with(csrf()))
                    .andExpect(status().isNoContent());
            assertThat(righe(optA)).isZero();
            assertThat(righe(optB)).isOne();
        }

        @Test
        @DisplayName("Limite per misura e fasce uguali rispondono 409")
        void limiteEDuplicati() throws Exception {
            aggiungi(optA, m01, giornaliera()).andExpect(status().isCreated());
            aggiungi(optA, m01, giornaliera()).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.messaggio").value("Esiste già una fascia uguale per questa misura"));
            for (int ora = 1; ora < 20; ora++) {
                aggiungi(optA, m01, corpo("GIORNALIERA", "null", "%02d:00".formatted(ora), "%02d:30".formatted(ora),
                        "IN_PRESENZA", null)).andExpect(status().isCreated());
            }
            aggiungi(optA, m01, corpo("GIORNALIERA", "null", "21:00", "22:00", "IN_PRESENZA", null))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.messaggio").value("Hai raggiunto il numero massimo di fasce per questa misura"));
            assertThat(righe(optA)).isEqualTo(20);
        }

        @ParameterizedTest(name = "{0}: 400 su «{2}»")
        @CsvSource(delimiter = '|', value = {
            "A distanza non ammessa|{\"ricorrenza\":\"GIORNALIERA\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"A_DISTANZA\",\"dal\":\"2027-01-04\"}|modalita",
            "Orario senza zero|{\"ricorrenza\":\"GIORNALIERA\",\"oraInizio\":\"9:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|oraInizio",
            "Fine prima dell'inizio|{\"ricorrenza\":\"GIORNALIERA\",\"oraInizio\":\"10:00\",\"oraFine\":\"09:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|oraFine",
            "Giorno ripetuto|{\"ricorrenza\":\"SETTIMANALE\",\"giorni\":[\"LUNEDI\",\"LUNEDI\"],\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|giorni",
            "Giorno ignoto|{\"ricorrenza\":\"SETTIMANALE\",\"giorni\":[\"MONDAY\"],\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|giorni",
            "Settimanale senza giorni|{\"ricorrenza\":\"SETTIMANALE\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|giorni",
            "Data inesistente|{\"ricorrenza\":\"MENSILE\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-02-30\"}|dal",
            "Data senza zeri|{\"ricorrenza\":\"MENSILE\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-1-4\"}|dal"
        })
        void corpiNonValidi(String caso, String corpo, String campo) throws Exception {
            aggiungi(optA, m01, corpo).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codice").value("BAD_REQUEST"))
                    .andExpect(jsonPath("$.messaggio").value("Controlla i campi della fascia"))
                    .andExpect(jsonPath("$.campi", hasKey(campo)));
            assertThat(righe(optA)).isZero();
        }

        @ParameterizedTest(name = "{0}: 400 sul formato di «{2}»")
        @CsvSource(delimiter = '|', value = {
            "Cadenza ignota|{\"ricorrenza\":\"ANNUALE\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|ricorrenza",
            "Orario numerico|{\"ricorrenza\":\"GIORNALIERA\",\"oraInizio\":900,\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|oraInizio",
            "Giorni non in lista|{\"ricorrenza\":\"SETTIMANALE\",\"giorni\":\"LUNEDI\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}|giorni",
            "Campo estraneo|{\"ricorrenza\":\"GIORNALIERA\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\",\"capienza\":3}|fascia"
        })
        void formatoNonValido(String caso, String corpo, String campo) throws Exception {
            aggiungi(optA, m01, corpo).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codice").value("BAD_REQUEST"))
                    .andExpect(jsonPath("$.messaggio").value("Formato dei dati non valido"))
                    .andExpect(jsonPath("$.campi", hasKey(campo)));
            assertThat(righe(optA)).isZero();
        }

        @ParameterizedTest(name = "{0}: 400 senza campi")
        @CsvSource(delimiter = '|', value = {
            "Chiave ripetuta|{\"ricorrenza\":\"GIORNALIERA\",\"ricorrenza\":\"MENSILE\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"}",
            "Contenuto dopo l'oggetto|{\"ricorrenza\":\"GIORNALIERA\",\"oraInizio\":\"09:00\",\"oraFine\":\"10:00\",\"modalita\":\"IN_PRESENZA\",\"dal\":\"2027-01-04\"} {}",
            "Lista invece di oggetto|[]",
            "Valore nullo|null",
            "Corpo vuoto|"
        })
        void corpiIlleggibili(String caso, String corpo) throws Exception {
            aggiungi(optA, m01, corpo == null ? "" : corpo).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codice").value("BAD_REQUEST"))
                    .andExpect(jsonPath("$.messaggio").value("Formato dei dati non valido"))
                    .andExpect(jsonPath("$.campi").isEmpty());
            assertThat(righe(optA)).isZero();
        }

        @Test
        @DisplayName("Un corpo oltre 4 KB è rifiutato senza leggerlo per intero")
        void corpoTroppoGrande() throws Exception {
            aggiungi(optA, m01, "{\"ricorrenza\":\"" + "G".repeat(5000) + "\"}").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campi.fascia").exists());
        }

        @Test
        @DisplayName("Periodo non valido o parametri mancanti nelle occorrenze")
        void periodoNonValido() throws Exception {
            mvc.perform(get(OCCORRENZE, optA).param("misuraId", String.valueOf(m01))
                            .param("dal", "2027-01-01").param("al", "2027-04-03")
                            .with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.messaggio").value("Controlla il periodo richiesto"))
                    .andExpect(jsonPath("$.campi.al").value("Consulta al massimo 92 giorni alla volta"));
            mvc.perform(get(OCCORRENZE, optA).with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.misuraId").exists());
            mvc.perform(get(OCCORRENZE, optA).param("misuraId", String.valueOf(m01)).param("dal", "domani")
                            .with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codice").value("BAD_REQUEST"));
            mvc.perform(get(OCCORRENZE, optA).param("misuraId", String.valueOf(m01)).param("dal", "+10000-01-01")
                            .with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.dal").exists());
        }
    }

    @Nested
    @DisplayName("Consultazione del Banco in «Registra l'accordo»")
    class Accordo {

        @Test
        @DisplayName("Il Banco vede le occorrenze future dell'erogatore assegnato e conferma con una di esse")
        void consultaEConferma() throws Exception {
            String json = testo(aggiungi(optA, m01, settimanale("[\"LUNEDI\"]", "09:00", "12:00"))
                    .andExpect(status().isCreated()));
            long fasciaId = ((Number) JsonPath.read(json, "$.id")).longValue();
            aggiungi(optB, m01, giornaliera()).andExpect(status().isCreated());
            UUID richiesta = inProgrammazione(optA, m01);

            String occorrenze = testo(mvc.perform(get(FASCE_ACCORDO, richiesta)
                            .param("dal", lunedi.toString()).param("al", lunedi.plusDays(13).toString())
                            .with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].fasciaId").value(fasciaId))
                    .andExpect(jsonPath("$[0].modalita").value("IN_PRESENZA")));
            String inizio = JsonPath.read(occorrenze, "$[0].inizio");

            mvc.perform(post(CONFERMA, richiesta).with(user(banco.toString()).roles("BANCO")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("""
                                    {"modalita":"IN_PRESENZA","dataOra":"%s","luogo":"Sede di esempio",
                                     "nomeReferente":"Nome","cognomeReferente":"Cognome","telefonoReferente":"+39 000 0000000"}
                                    """.formatted(inizio)))
                    .andExpect(status().isOk());
            Instant concordato = dataAccordo(richiesta);

            mvc.perform(put(FASCIA, m01, fasciaId).with(user(optA.toString()).roles("OPT")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(settimanale("[\"MARTEDI\"]", "14:00", "15:00")))
                    .andExpect(status().isOk());
            mvc.perform(delete(FASCIA, m01, fasciaId).with(user(optA.toString()).roles("OPT")).with(csrf()))
                    .andExpect(status().isNoContent());

            assertThat(dati.stato(richiesta)).isEqualTo("CONFERMATA");
            assertThat(dataAccordo(richiesta)).isEqualTo(concordato).isEqualTo(Instant.parse(
                    OffsetDateTime.parse(inizio).toInstant().toString()));
        }

        @Test
        @DisplayName("Senza calendario la lista è vuota e resta l'inserimento manuale")
        void senzaCalendario() throws Exception {
            UUID richiesta = inProgrammazione(optA, m01);

            mvc.perform(get(FASCE_ACCORDO, richiesta).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isOk()).andExpect(content().json("[]"));
        }

        @Test
        @DisplayName("Solo il Banco consulta, solo su una richiesta In programmazione")
        void permessiEStato() throws Exception {
            UUID presa = dati.richiesta(titolare, m01, "napoli", "PRESA_IN_CARICO", Instant.parse("2026-11-02T09:00:00Z"));
            UUID programmata = inProgrammazione(optA, m01);

            mvc.perform(get(FASCE_ACCORDO, presa).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isConflict());
            mvc.perform(get(FASCE_ACCORDO, programmata).with(user(optA.toString()).roles("OPT")))
                    .andExpect(status().isForbidden());
            mvc.perform(get(FASCE_ACCORDO, UUID.randomUUID()).with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isNotFound());
            mvc.perform(get(FASCE_ACCORDO, programmata).param("al", "2020-01-01")
                            .with(user(banco.toString()).roles("BANCO")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.campi.al").exists());
        }
    }

    private ResultActions aggiungi(UUID opt, long misuraId, String corpo) throws Exception {
        return mvc.perform(post(FASCE, misuraId).with(user(opt.toString()).roles("OPT")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private String settimanale(String giorni, String inizio, String fine) {
        return corpo("SETTIMANALE", giorni, inizio, fine, "IN_PRESENZA", null);
    }

    private String giornaliera() {
        return corpo("GIORNALIERA", "[]", "09:00", "10:00", "IN_PRESENZA", null);
    }

    private String corpo(String ricorrenza, String giorni, String inizio, String fine, String modalita, LocalDate al) {
        return """
                {"ricorrenza":"%s","giorni":%s,"oraInizio":"%s","oraFine":"%s","modalita":"%s","dal":"%s","al":%s}
                """.formatted(ricorrenza, giorni, inizio, fine, modalita, lunedi, al == null ? "null" : "\"" + al + "\"");
    }

    private UUID inProgrammazione(UUID erogatore, long misuraId) {
        UUID richiesta = dati.richiesta(titolare, misuraId, "napoli", "PRESA_IN_CARICO",
                Instant.parse("2026-11-02T09:00:00Z"));
        jdbc.update("update richieste set stato = 'IN_PROGRAMMAZIONE', erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE' "
                + "where id = ?", erogatore, richiesta);
        return richiesta;
    }

    private Instant dataAccordo(UUID richiesta) {
        return jdbc.queryForObject("select accordo_data_ora from richieste where id = ?", Timestamp.class,
                richiesta).toInstant();
    }

    private int righe(UUID opt) {
        return jdbc.queryForObject("select count(*) from catalogo_fasce_offerta where opt_id = ?", Integer.class, opt);
    }

    private static String testo(ResultActions esito) throws Exception {
        return esito.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
