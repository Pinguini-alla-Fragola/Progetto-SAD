package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Collaudo della #312 per la User Story #256: numero facoltativo di persone di un nucleo familiare a cui serve la
 * misura.
 *
 * <p>Invio e consultazione via HTTP con la catena di sicurezza attiva, su PostgreSQL 17 in Docker. Per ogni invio si
 * controlla anche la riga salvata, non solo la risposta. Il comportamento del modulo nel browser (comparsa del campo,
 * corpo inviato, errori sul campo) è collaudato in {@code src/test/js/collaudo-persone-nucleo.test.mjs}. Le
 * richieste sono senza descrizione, così il servizio di oscuramento (#257) non entra in gioco. Dati sintetici.</p>
 */
@IntegrazionePostgresql
@DisplayName("Conteggio delle persone di un nucleo nelle richieste (#312, US #256)")
class ConteggioPersoneNucleoIntegrazioneTest {

    private static final String ERRORE_NUCLEO = "Indica un numero intero di persone, almeno 1";
    private static final String ERRORE_PERSONA = "Il numero di persone si indica solo per un nucleo familiare";
    private static final String CONTROLLA_CAMPI = "Controlla i campi della richiesta";
    private static final String FORMATO_NON_VALIDO = "Formato dei dati non valido";
    private static final String VINCOLO = "ck_richieste_persone_nucleo";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID titolare;
    private UUID altraOpt;
    private UUID banco;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        titolare = dati.opt("OPT titolare", "napoli");
        altraOpt = dati.opt("OPT estranea", "napoli");
        banco = dati.banco("Banco");
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Criteri di accettazione
    // ---------------------------------------------------------------------------------------------------------------

    @Nested
    @DisplayName("Criterio 1: nel modulo il campo facoltativo esiste e si apre solo per «Nucleo familiare»")
    class CampoNelModulo {

        @Test
        @DisplayName("Il modulo ha «Persona» selezionata e il campo del conteggio nascosto, disattivato e facoltativo")
        void campoNascostoEFacoltativo() throws Exception {
            String pagina = mvc.perform(get("/richieste/nuova").with(come(titolare, "OPT")))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

            // Ogni radio con la sua etichetta: valore, testo della label che lo contiene e selezione sullo stesso
            // elemento, qualunque sia l'ordine degli attributi.
            var radio = etichette(pagina).stream()
                    .flatMap(etichetta -> aperture(etichetta.interno(), "input").stream()
                            .filter(input -> "radio".equals(input.get("type"))
                                    && "tipoDestinatario".equals(input.get("name")))
                            .map(input -> new Radio(input.get("value"), testo(etichetta.interno()),
                                    input.containsKey("checked"))))
                    .toList();
            assertThat(radio).containsExactlyInAnyOrder(
                    new Radio("PERSONA", "Persona", true),
                    new Radio("NUCLEO", "Nucleo familiare", false));

            Apertura contenitore = unico(aperture(pagina, "div"), "id", "campo-persone-nucleo");
            assertThat(contenitore.attributi()).containsKey("hidden");
            String interno = pagina.substring(contenitore.fine(), pagina.indexOf("</div>", contenitore.fine()));
            Map<String, String> campo = unico(aperture(interno, "input"), "name", "personeNucleo").attributi();
            assertThat(campo).containsEntry("type", "number").containsEntry("min", "1").containsEntry("step", "1")
                    .containsEntry("max", "2147483647").containsKey("disabled").containsKey("id");
            assertThat(campo).as("il conteggio è facoltativo").doesNotContainKey("required");

            // L'etichetta del conteggio punta proprio all'input controllato.
            var etichettaCampo = etichette(pagina).stream()
                    .filter(etichetta -> campo.get("id").equals(etichetta.attributi().get("for")))
                    .toList();
            assertThat(etichettaCampo).hasSize(1);
            assertThat(testo(etichettaCampo.getFirst().interno()))
                    .isEqualTo("Persone a cui serve la misura Facoltativo");

            // Aiuto ed errore citati da aria-describedby esistono e stanno nel contenitore del campo.
            assertThat(campo.get("aria-describedby").split("\\s+"))
                    .containsExactlyInAnyOrder("aiuto-nucleo", "errore-personeNucleo");
            assertThat(aperture(interno, "p").stream().map(p -> p.attributi().get("id")))
                    .contains("aiuto-nucleo", "errore-personeNucleo");
        }
    }

    @Nested
    @DisplayName("Criterio 2: nucleo con il campo vuoto, la richiesta è accettata con il dato assente")
    class CampoVuoto {

        @ParameterizedTest(name = "corpo con {0}")
        @ValueSource(strings = {"chiave omessa", "valore null"})
        @DisplayName("Chiave omessa o null: 201, colonna vuota, dettaglio senza conteggio")
        void accettataSenzaConteggio(String forma) throws Exception {
            String campo = "valore null".equals(forma) ? ",\"personeNucleo\":null" : "";

            UUID id = inviaConSuccesso(corpo("NUCLEO", campo));

            assertThat(personeSalvate(id)).isNull();
            assertThat(tipoSalvato(id)).isEqualTo("NUCLEO");
            for (var lettore : List.of(come(titolare, "OPT"), come(banco, "BANCO"))) {
                mvc.perform(get("/api/richieste/{id}", id).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.tipoDestinatario").value("NUCLEO"))
                        .andExpect(jsonPath("$.personeNucleo").doesNotExist());
                assertThat(pagina(id, lettore)).contains("Nucleo familiare").doesNotContain("Nucleo familiare ·");
            }
        }
    }

    @Nested
    @DisplayName("Criterio 3: un intero da 1 in su viene salvato ed è consultabile da Banco e OPT titolare")
    class ValoreValido {

        @ParameterizedTest(name = "{0} persone")
        @ValueSource(ints = {1, 3, Integer.MAX_VALUE})
        @DisplayName("Il valore inviato è quello salvato e quello mostrato a titolare e Banco, API e pagina")
        void salvatoEConsultabile(int persone) throws Exception {
            UUID id = inviaConSuccesso(corpo("NUCLEO", ",\"personeNucleo\":" + persone));

            assertThat(personeSalvate(id)).isEqualTo(persone);
            String atteso = "Nucleo familiare · " + persone + (persone == 1 ? " persona" : " persone");
            for (var lettore : List.of(come(titolare, "OPT"), come(banco, "BANCO"))) {
                mvc.perform(get("/api/richieste/{id}", id).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.personeNucleo").value(persone));
                mvc.perform(get("/api/richieste").param("ids", id.toString()).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$[0].personeNucleo").value(persone));
                assertThat(pagina(id, lettore)).contains(atteso);
            }
        }

        @Test
        @DisplayName("Pratica assegnata dal Banco: titolare e Banco vedono il conteggio, l'erogatore no, gli estranei nulla")
        void regoleDiAccessoSullaPraticaAssegnata() throws Exception {
            UUID id = inviaConSuccesso(corpo("NUCLEO", ",\"personeNucleo\":3"));
            UUID erogatore = dati.operatore("Operatore assegnato", "INTERNO_BANCO", "napoli", false, m01);
            UUID operatoreEstraneo = dati.operatore("Operatore estraneo", "INTERNO_BANCO", "napoli", false, m01);

            assegnaConIlFlussoDelBanco(id, erogatore);

            assertThat(dati.stato(id)).isEqualTo("IN_PROGRAMMAZIONE");
            assertThat(dati.erogatoreAssegnato(id)).isEqualTo(erogatore);
            assertThat(dati.ambitoAssegnato(id)).isEqualTo("STESSO_COMUNE");
            assertThat(personeSalvate(id)).as("nessuna transizione cambia il conteggio").isEqualTo(3);

            for (UUID account : List.of(titolare, banco)) {
                boolean delBanco = account.equals(banco);
                var lettore = come(account, delBanco ? "BANCO" : "OPT");
                mvc.perform(get("/api/richieste/{id}", id).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.richiesta.stato").value("IN_PROGRAMMAZIONE"))
                        .andExpect(delBanco ? jsonPath("$.erogatoreAssegnatoId").value(erogatore.toString())
                                : jsonPath("$.erogatoreAssegnatoId").doesNotHaveJsonPath())
                        .andExpect(jsonPath("$.personeNucleo").value(3));
                assertThat(pagina(id, lettore)).contains("Nucleo familiare · 3 persone");
            }
            mvc.perform(get("/api/richieste/{id}", id).with(come(erogatore, "OPERATORE")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.richiesta.stato").value("IN_PROGRAMMAZIONE"))
                    .andExpect(jsonPath("$.erogatoreAssegnatoId").value(erogatore.toString()))
                    .andExpect(jsonPath("$.tipoDestinatario").value("NUCLEO"))
                    .andExpect(jsonPath("$.personeNucleo").doesNotExist());
            assertThat(pagina(id, come(erogatore, "OPERATORE")))
                    .contains("Nucleo familiare").doesNotContain("Nucleo familiare ·", "3 persone");
            mvc.perform(get("/api/richieste/{id}", id).with(come(altraOpt, "OPT"))).andExpect(status().isForbidden());
            mvc.perform(get("/api/richieste/{id}", id).with(come(operatoreEstraneo, "OPERATORE")))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/richieste/{id}", id).with(come(altraOpt, "OPT"))).andExpect(status().isForbidden());
            mvc.perform(get("/api/richieste/{id}", id)).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/richieste").param("ids", id.toString()).with(come(altraOpt, "OPT")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        }

        @Test
        @DisplayName("Il conteggio resta consultabile anche dopo l'annullamento della pratica")
        void restaDopoLAnnullamento() throws Exception {
            UUID id = inviaConSuccesso(corpo("NUCLEO", ",\"personeNucleo\":4"));

            mvc.perform(post("/api/richieste/{id}/annullamento", id).with(come(titolare, "OPT")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"motivo\":\"Motivo sintetico di annullamento\"}"))
                    .andExpect(status().isOk());

            assertThat(dati.stato(id)).isEqualTo("ANNULLATA");
            assertThat(personeSalvate(id)).isEqualTo(4);
            for (var lettore : List.of(come(titolare, "OPT"), come(banco, "BANCO"))) {
                mvc.perform(get("/api/richieste/{id}", id).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.personeNucleo").value(4));
            }
        }

        @Test
        @DisplayName("Idempotenza: stesso conteggio stessa richiesta; conteggio diverso o tolto con la stessa chiave è 409")
        void conteggioNelConfrontoDeiRitenti() throws Exception {
            String chiave = UUID.randomUUID().toString();
            String risposta = invia(corpo("NUCLEO", ",\"personeNucleo\":3"), chiave)
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            UUID id = UUID.fromString(JsonPath.read(risposta, "$.id"));

            invia(corpo("NUCLEO", ",\"personeNucleo\":3"), chiave)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(id.toString()));
            invia(corpo("NUCLEO", ",\"personeNucleo\":4"), chiave)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.codice").value("CONFLICT"));
            invia(corpo("NUCLEO", ""), chiave)
                    .andExpect(status().isConflict());

            assertThat(righe()).isEqualTo(1);
            assertThat(jdbc.queryForObject("select id from richieste where titolare_id = ? and riferimento_invio = ?",
                    UUID.class, titolare, UUID.fromString(chiave))).isEqualTo(id);
            assertThat(personeSalvate(id)).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("Criterio 4: un valore non intero, zero o negativo è rifiutato con l'errore sul campo")
    class ValoreNonValido {

        @ParameterizedTest(name = "personeNucleo = {0}")
        @ValueSource(strings = {"0", "-1", "-37", "-2147483648"})
        @DisplayName("Zero e negativi: 400 sul campo personeNucleo, nessuna richiesta, nessun valore riportato")
        void zeroENegativi(String valore) throws Exception {
            String risposta = invia(corpo("NUCLEO", ",\"personeNucleo\":" + valore), UUID.randomUUID().toString())
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codice").value("BAD_REQUEST"))
                    .andExpect(jsonPath("$.messaggio").value(CONTROLLA_CAMPI))
                    .andExpect(jsonPath("$.campi.personeNucleo").value(ERRORE_NUCLEO))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

            assertThat(campiInErrore(risposta)).containsExactly("personeNucleo");
            assertThat(righe()).as("nessuna richiesta creata").isZero();
            if (!"0".equals(valore)) {
                assertThat(risposta).doesNotContain(valore);
            }
        }

        @ParameterizedTest(name = "personeNucleo = {0}")
        @ValueSource(strings = {"4.75", "1.5", "3.0", "\"3\"", "true", "2147483648"})
        @DisplayName("Frazionari, numeri come testo, booleani e oltre l'intero a 32 bit: 400 sul campo, nessuna richiesta")
        void nonInteri(String valore) throws Exception {
            String risposta = invia(corpo("NUCLEO", ",\"personeNucleo\":" + valore), UUID.randomUUID().toString())
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codice").value("BAD_REQUEST"))
                    .andExpect(jsonPath("$.messaggio").value(FORMATO_NON_VALIDO))
                    .andExpect(jsonPath("$.campi.personeNucleo").value(ERRORE_NUCLEO))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

            assertThat(righe()).as("nessuna richiesta creata").isZero();
            assertThat(risposta).doesNotContain(valore.replace("\"", ""));
        }

        @Test
        @DisplayName("Il database rifiuta da solo un conteggio minore di 1 (vincolo, SQLSTATE 23514)")
        void vincoloDelDatabaseSulMinimo() {
            UUID id = richiestaPreesistente("NUCLEO");

            assertThatThrownBy(() -> jdbc.update("update richieste set persone_nucleo = 0 where id = ?", id))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23514"))
                    .hasMessageContaining(VINCOLO);
            assertThat(personeSalvate(id)).isNull();
        }
    }

    @Nested
    @DisplayName("Criterio 5: per «Persona» il conteggio non esiste e un valore inviato al server è rifiutato")
    class Persona {

        @ParameterizedTest(name = "personeNucleo = {0}")
        @ValueSource(ints = {1, 3, 0})
        @DisplayName("Persona con un conteggio: 400 sul campo con il messaggio dedicato, nessuna richiesta")
        void conteggioPerPersonaRifiutato(int persone) throws Exception {
            String risposta = invia(corpo("PERSONA", ",\"personeNucleo\":" + persone), UUID.randomUUID().toString())
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.messaggio").value(CONTROLLA_CAMPI))
                    .andExpect(jsonPath("$.campi.personeNucleo").value(ERRORE_PERSONA))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

            assertThat(campiInErrore(risposta)).containsExactly("personeNucleo");
            assertThat(righe()).isZero();
        }

        @Test
        @DisplayName("Persona senza conteggio, o con null come fa il modulo che omette il campo: 201 e dato assente")
        void personaSenzaConteggio() throws Exception {
            for (String campo : List.of("", ",\"personeNucleo\":null")) {
                UUID id = inviaConSuccesso(corpo("PERSONA", campo));

                assertThat(personeSalvate(id)).isNull();
                mvc.perform(get("/api/richieste/{id}", id).with(come(banco, "BANCO")))
                        .andExpect(jsonPath("$.tipoDestinatario").value("PERSONA"))
                        .andExpect(jsonPath("$.personeNucleo").doesNotExist());
            }
            assertThat(righe()).isEqualTo(2);
        }

        @Test
        @DisplayName("Il database rifiuta da solo un conteggio su una richiesta per una persona (SQLSTATE 23514)")
        void vincoloDelDatabaseSullaPersona() {
            UUID id = richiestaPreesistente("PERSONA");

            assertThatThrownBy(() -> jdbc.update("update richieste set persone_nucleo = 2 where id = ?", id))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23514"))
                    .hasMessageContaining(VINCOLO);
            assertThat(personeSalvate(id)).isNull();
        }
    }

    @Nested
    @DisplayName("Criterio 6: una richiesta registrata senza il dato resta consultabile con il dato assente")
    class RichiestePreesistenti {

        @Test
        @DisplayName("La colonna aggiunta è facoltativa e senza valore predefinito")
        void colonnaFacoltativaSenzaDefault() {
            var colonna = jdbc.queryForMap("""
                    select is_nullable, column_default, data_type from information_schema.columns
                    where table_schema = current_schema() and table_name = 'richieste' and column_name = 'persone_nucleo'
                    """);

            assertThat(colonna).containsEntry("is_nullable", "YES").containsEntry("data_type", "integer");
            assertThat(colonna.get("column_default")).isNull();
        }

        @Test
        @DisplayName("Nucleo e persona registrati prima del campo: API, lettura in blocco e pagina senza conteggio")
        void consultabiliSenzaConteggio() throws Exception {
            UUID nucleo = richiestaPreesistente("NUCLEO");
            UUID persona = richiestaPreesistente("PERSONA");

            for (var lettore : List.of(come(titolare, "OPT"), come(banco, "BANCO"))) {
                mvc.perform(get("/api/richieste/{id}", nucleo).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.tipoDestinatario").value("NUCLEO"))
                        .andExpect(jsonPath("$.personeNucleo").doesNotExist());
                mvc.perform(get("/api/richieste/{id}", persona).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.tipoDestinatario").value("PERSONA"))
                        .andExpect(jsonPath("$.personeNucleo").doesNotExist());
                mvc.perform(get("/api/richieste").param("ids", nucleo.toString()).with(lettore))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$[0].richiesta.id").value(nucleo.toString()))
                        .andExpect(jsonPath("$[0].personeNucleo").doesNotExist());
                assertThat(pagina(nucleo, lettore)).contains("Nucleo familiare").doesNotContain("Nucleo familiare ·");
                assertThat(pagina(persona, lettore)).contains("Persona");
            }
            assertThat(personeSalvate(nucleo)).isNull();
            assertThat(personeSalvate(persona)).isNull();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Supporto
    // ---------------------------------------------------------------------------------------------------------------

    private String corpo(String tipo, String campoPersone) {
        return "{\"misuraId\":" + m01 + ",\"tipoDestinatario\":\"" + tipo + "\",\"comuneCodice\":\"napoli\""
                + campoPersone + "}";
    }

    private ResultActions invia(String corpo, String chiave) throws Exception {
        return mvc.perform(post("/api/richieste").contentType(MediaType.APPLICATION_JSON).content(corpo)
                .header("Idempotency-Key", chiave)
                .with(come(titolare, "OPT")).with(csrf()));
    }

    private UUID inviaConSuccesso(String corpo) throws Exception {
        String risposta = invia(corpo, UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(JsonPath.read(risposta, "$.id"));
    }

    /** Richiesta inserita come prima della V46: nessun valore nella colonna del conteggio. */
    private UUID richiestaPreesistente(String tipo) {
        UUID id = dati.richiesta(titolare, m01, "napoli", "CREATA", Instant.parse("2026-11-02T09:00:00Z"));
        jdbc.update("update richieste set tipo_destinatario = ? where id = ?", tipo, id);
        return id;
    }

    private static RequestPostProcessor come(UUID account, String ruolo) {
        return user(account.toString()).roles(ruolo);
    }

    private String pagina(UUID id, RequestPostProcessor lettore) throws Exception {
        return mvc.perform(get("/richieste/{id}", id).with(lettore))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /**
     * Percorso reale dell'assegnazione: il Banco prende in carico, interpella l'erogatore nello stesso comune, che si
     * dichiara disponibile, e lo assegna.
     */
    private void assegnaConIlFlussoDelBanco(UUID richiesta, UUID erogatore) throws Exception {
        mvc.perform(post("/api/richieste/{id}/presa-in-carico", richiesta).with(come(banco, "BANCO")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("PRESA_IN_CARICO"));
        String creato = mvc.perform(post("/api/richieste/{id}/contatti", richiesta).with(come(banco, "BANCO"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"erogatoreId\":\"" + erogatore + "\",\"ambito\":\"STESSO_COMUNE\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        UUID contatto = UUID.fromString(JsonPath.read(creato, "$.id"));
        mvc.perform(post("/api/contatti-disponibilita/{id}/risposta", contatto).with(come(erogatore, "OPERATORE"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"disponibile\":true}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/contatti-disponibilita/{id}/assegnazione", contatto).with(come(banco, "BANCO"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("IN_PROGRAMMAZIONE"));
    }

    /** Radio del destinatario: valore, testo della label che lo contiene e selezione iniziale. */
    private record Radio(String valore, String etichetta, boolean selezionato) {
    }

    /** Tag di apertura: attributi in qualsiasi ordine e posizione subito dopo il {@code >}. */
    private record Apertura(Map<String, String> attributi, int fine) {
        String get(String nome) {
            return attributi.get(nome);
        }

        boolean containsKey(String nome) {
            return attributi.containsKey(nome);
        }
    }

    /** Elemento {@code label} con i suoi attributi e il markup interno. */
    private record Etichetta(Map<String, String> attributi, String interno) {
    }

    private static final Pattern ATTRIBUTO =
            Pattern.compile("([\\w:-]+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+)))?");
    private static final Pattern ETICHETTA =
            Pattern.compile("<label\\b([^>]*)>(.*?)</label>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static List<Apertura> aperture(String markup, String nome) {
        return Pattern.compile("<" + nome + "\\b([^>]*)>", Pattern.CASE_INSENSITIVE).matcher(markup).results()
                .map(trovato -> new Apertura(attributi(trovato.group(1)), trovato.end())).toList();
    }

    private static List<Etichetta> etichette(String markup) {
        return ETICHETTA.matcher(markup).results()
                .map(trovato -> new Etichetta(attributi(trovato.group(1)), trovato.group(2))).toList();
    }

    /** Attributi in qualsiasi ordine; quelli senza valore, come {@code hidden}, hanno valore vuoto. */
    private static Map<String, String> attributi(String testo) {
        Map<String, String> attributi = new HashMap<>();
        ATTRIBUTO.matcher(testo.replaceFirst("/\\s*$", "")).results().forEach(trovato -> attributi.put(
                trovato.group(1).toLowerCase(Locale.ROOT),
                trovato.group(2) != null ? trovato.group(2)
                        : trovato.group(3) != null ? trovato.group(3)
                        : trovato.group(4) != null ? trovato.group(4) : ""));
        return attributi;
    }

    /** L'unico tag con quell'attributo e quel valore. */
    private static Apertura unico(List<Apertura> tag, String attributo, String valore) {
        var trovati = tag.stream().filter(t -> valore.equals(t.get(attributo))).toList();
        assertThat(trovati).as("un solo tag con %s=\"%s\"", attributo, valore).hasSize(1);
        return trovati.getFirst();
    }

    /** Testo visibile del markup: senza tag e con gli spazi compattati. */
    private static String testo(String markup) {
        return markup.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").strip();
    }

    private static Set<String> campiInErrore(String risposta) {
        Map<String, Object> campi = JsonPath.read(risposta, "$.campi");
        return campi.keySet();
    }

    private Integer personeSalvate(UUID id) {
        return jdbc.queryForObject("select persone_nucleo from richieste where id = ?", Integer.class, id);
    }

    private String tipoSalvato(UUID id) {
        return jdbc.queryForObject("select tipo_destinatario from richieste where id = ?", String.class, id);
    }

    private int righe() {
        return jdbc.queryForObject("select count(*) from richieste", Integer.class);
    }

    private static String sqlState(Throwable errore) {
        for (Throwable causa = errore; causa != null; causa = causa.getCause()) {
            if (causa instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }
}
