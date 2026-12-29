package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Test della technical task #171, criterio 4: «Dalla schermata di dettaglio, verificare la conferma
 * con motivo facoltativo in Creata e obbligatorio negli altri stati in cui l'annullamento è
 * disponibile» (US #54, vista collegata con la #170).
 *
 * <p>Questa classe verifica la parte decisa dal server nella pagina {@code GET /richieste/{id}},
 * resa da {@link ContattiViewController} con PostgreSQL e catena di sicurezza reali:</p>
 * <ul>
 *   <li>il form di annullamento compare solo a chi può annullare (Banco, OPT richiedente, erogatore
 *       assegnato) e mai su una pratica già Annullata;</li>
 *   <li>il form dichiara il motivo facoltativo in Creata e obbligatorio negli altri stati, con
 *       {@code data-motivo-obbligatorio}, l'attributo {@code required} e l'etichetta;</li>
 *   <li>quanto annunciato dalla vista coincide con ciò che il comando accetta: dove il motivo è
 *       facoltativo un comando senza motivo riesce, dove è obbligatorio riceve {@code 400}.</li>
 * </ul>
 *
 * <p>Il form sta nel dialog {@code #dialogo-annullamento}, aperto dalla voce {@code #menu-annulla}. Il comportamento
 * nel browser (apertura del dialog, blocco del motivo mancante, corpo inviato, errori mostrati) è verificato in
 * {@code src/test/js/annullamento-dettaglio.test.mjs}.</p>
 */
@IntegrazionePostgresql
@DisplayName("#171 Criterio 4: annullamento dalla schermata di dettaglio (US #54, vista #170)")
class AnnullamentoDettaglioVistaTest {

    private static final String DETTAGLIO = "/richieste/{id}";
    private static final String ANNULLAMENTO = "/api/richieste/{id}/annullamento";
    private static final Instant INVIATA_IL = Instant.parse("2026-11-02T09:00:00Z");
    private static final Instant DATA_ACCORDO = Instant.parse("2027-01-15T10:00:00Z");
    private static final Pattern MAIN = Pattern.compile("<main id=\"contenuto\".*?</main>", Pattern.DOTALL);
    private static final Pattern APERTURA_MAIN = Pattern.compile("<main id=\"contenuto\"[^>]*>");

    /** Stato di partenza della pratica e presenza di un erogatore assegnato. */
    enum Partenza {
        CREATA("CREATA", false, false),
        PRESA_IN_CARICO("PRESA_IN_CARICO", false, true),
        IN_PROGRAMMAZIONE("IN_PROGRAMMAZIONE", true, true),
        CONFERMATA("CONFERMATA", true, true),
        RIFIUTATA_SENZA_EROGATORE("RIFIUTATA", false, true),
        RIFIUTATA_DOPO_ASSEGNAZIONE("RIFIUTATA", true, true);

        private final String stato;
        private final boolean assegnata;
        private final boolean motivoObbligatorio;

        Partenza(String stato, boolean assegnata, boolean motivoObbligatorio) {
            this.stato = stato;
            this.assegnata = assegnata;
            this.motivoObbligatorio = motivoObbligatorio;
        }
    }

    /** Erogatori che possono risultare assegnati, uno per tipologia della tabella della #54. */
    enum Erogatore {
        OPT,
        OPT_TRAMITE_PROFESSIONISTA,
        OPERATORE_INTERNO,
        OPERATORE_ESTERNO
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private DatiSintetici dati;
    private long m01;
    private UUID banco;
    private UUID titolare;
    private UUID optEstranea;
    private UUID optErogatrice;
    private UUID optTramiteProfessionista;
    private UUID operatoreInterno;
    private UUID operatoreEsterno;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        m01 = dati.misura("M01");
        banco = dati.banco("Banco di coordinamento");
        titolare = dati.opt("OPT richiedente", "napoli");
        optEstranea = dati.opt("OPT estranea", "napoli");
        optErogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(optErogatrice, m01);
        optTramiteProfessionista = dati.opt("OPT tramite professionista", "napoli");
        jdbc.update("""
                insert into catalogo_offerte_opt (opt_id, misura_id, attiva, tramite_professionista)
                values (?, ?, true, true)
                """, optTramiteProfessionista, m01);
        operatoreInterno = dati.operatore("Operatore interno", "INTERNO_BANCO", "napoli", false, m01);
        operatoreEsterno = dati.operatore("Operatore esterno", "ESTERNO_PAGATO_BANCO", "napoli", false, m01);
    }

    @Nested
    @DisplayName("Il form compare a chi può annullare, con il motivo facoltativo solo in Creata")
    class FormPerRuoloEStato {

        static Stream<Arguments> coordinatoreEPartenza() {
            return Stream.of("BANCO", "OPT_RICHIEDENTE").flatMap(attore -> Stream.of(Partenza.values())
                    .map(partenza -> Arguments.of(attore, partenza)));
        }

        @ParameterizedTest(name = "{0} apre una pratica {1}")
        @MethodSource("coordinatoreEPartenza")
        @DisplayName("Banco e OPT richiedente vedono un solo form, con il motivo obbligatorio fuori da Creata")
        void bancoERichiedente(String chi, Partenza partenza) throws Exception {
            UUID id = richiesta(partenza, optErogatrice);
            Attore attore = "BANCO".equals(chi) ? new Attore(banco, "BANCO") : opt(titolare);

            String pagina = pagina(attore, id);

            assertFormDiAnnullamento(pagina, partenza.motivoObbligatorio);
            assertThat(dati.stato(id)).as("aprire il dettaglio non cambia lo stato").isEqualTo(partenza.stato);
        }

        static Stream<Arguments> erogatoreEPartenza() {
            return Stream.of(Erogatore.values()).flatMap(tipo -> Stream.of(Partenza.values())
                    .filter(partenza -> partenza.assegnata)
                    .map(partenza -> Arguments.of(tipo, partenza)));
        }

        @ParameterizedTest(name = "{0} assegnato apre una pratica {1}")
        @MethodSource("erogatoreEPartenza")
        @DisplayName("L'erogatore assegnato vede il form con il motivo obbligatorio")
        void erogatoreAssegnato(Erogatore tipo, Partenza partenza) throws Exception {
            Attore assegnato = erogatore(tipo);
            UUID id = richiesta(partenza, assegnato.id());

            assertFormDiAnnullamento(pagina(assegnato, id), true);
        }

        @ParameterizedTest(name = "pratica Annullata partendo da {0}")
        @EnumSource(Partenza.class)
        @DisplayName("Su una pratica già Annullata nessuno vede il form; la pagina mostra la pratica chiusa")
        void praticaAnnullata(Partenza partenza) throws Exception {
            UUID id = richiesta(partenza, optErogatrice);
            String corpo = partenza.motivoObbligatorio ? "{\"motivo\":\"Motivo sintetico\"}" : null;
            annulla(new Attore(banco, "BANCO"), id, corpo).andExpect(status().isOk());

            // La OPT titolare ha la sua pagina, verificata in DettaglioTitolareVistaTest.
            var lettori = partenza.assegnata
                    ? Stream.of(new Attore(banco, "BANCO"), opt(optErogatrice))
                    : Stream.of(new Attore(banco, "BANCO"));
            for (Attore lettore : lettori.toList()) {
                String pagina = pagina(lettore, id);
                assertThat(pagina).contains("data-stato=\"ANNULLATA\"")
                        .contains("Richiesta annullata")
                        .contains("mentre era «" + etichetta(partenza) + "»")
                        .contains("La pratica è chiusa")
                        .doesNotContain("id=\"dialogo-annullamento\"")
                        .doesNotContain("id=\"menu-annulla\"")
                        .doesNotContain("id=\"form-annullamento\"")
                        .doesNotContain("id=\"annulla-richiesta\"");
                if (partenza.stato.equals("RIFIUTATA")) {
                    assertThat(pagina).doesNotContain(", interrotta qui");
                } else {
                    assertThat(pagina).contains(", interrotta qui");
                }
            }
        }

        @Test
        @DisplayName("Un annullamento registrato prima che si salvasse lo stato precedente mostra solo «Richiesta annullata»")
        void annullataSenzaStatoPrecedente() throws Exception {
            UUID id = richiesta(Partenza.CONFERMATA, optErogatrice);
            annulla(new Attore(banco, "BANCO"), id, "{\"motivo\":\"Motivo sintetico\"}").andExpect(status().isOk());
            jdbc.update("update richieste set stato_prima_annullamento = null where id = ?", id);

            assertThat(pagina(new Attore(banco, "BANCO"), id))
                    .contains("Richiesta annullata")
                    .doesNotContain("mentre era")
                    .doesNotContain(", interrotta qui")
                    .contains("Appuntamento annullato")
                    .contains("La pratica è chiusa");
        }

        @Test
        @DisplayName("La pratica annullata mostra quando è stata annullata, letto dallo storico dei cambi di stato")
        void istanteDellAnnullamento() throws Exception {
            UUID id = richiesta(Partenza.CREATA, optErogatrice);
            annulla(new Attore(banco, "BANCO"), id, null).andExpect(status().isOk());
            Instant annullataIl = jdbc.queryForObject("""
                    select avvenuta_il from richieste_transizioni where richiesta_id = ? and stato_a = 'ANNULLATA'
                    """, Timestamp.class, id).toInstant();

            assertThat(pagina(new Attore(banco, "BANCO"), id))
                    .containsPattern("<span class=\"passo-nota\">(?:Il |L’)<time datetime=\"" + annullataIl + "\"");
        }

        private static String etichetta(Partenza partenza) {
            return switch (partenza.stato) {
                case "CREATA" -> "Creata";
                case "PRESA_IN_CARICO" -> "Presa in carico";
                case "IN_PROGRAMMAZIONE" -> "In programmazione";
                case "CONFERMATA" -> "Confermata";
                default -> "Rifiutata";
            };
        }

        @Test
        @DisplayName("Chi non può annullare non riceve il dettaglio: OPT estranea, operatore non assegnato, candidato interpellato")
        void nonAutorizzati() throws Exception {
            UUID id = richiesta(Partenza.PRESA_IN_CARICO, null);
            interpella(id, operatoreEsterno);

            for (Attore estraneo : new Attore[] {opt(optEstranea), operatore(operatoreInterno), operatore(operatoreEsterno)}) {
                MvcResult esito = mvc.perform(get(DETTAGLIO, id)
                                .with(user(estraneo.id().toString()).roles(estraneo.ruolo())))
                        .andExpect(status().isForbidden()).andReturn();
                assertThat(testo(esito)).as("pagina vista da %s", estraneo)
                        .doesNotContain("form-annullamento")
                        .doesNotContain("Descrizione sintetica riservata");
            }
            assertThat(dati.stato(id)).isEqualTo("PRESA_IN_CARICO");
        }

        @ParameterizedTest(name = "pratica {0}")
        @EnumSource(value = Partenza.class, names = {"CREATA", "CONFERMATA"})
        @DisplayName("La pagina servita carica il modulo del dettaglio e mette il form nel contenitore da cui si avvia")
        void paginaCollegataAlModulo(Partenza partenza) throws Exception {
            UUID id = richiesta(partenza, optErogatrice);

            String pagina = pagina(opt(titolare), id);

            // I moduli hanno la versione nel percorso: /js/{versione}/pagina-richiesta.js.
            assertThat(conta(pagina.replaceAll("/js/[0-9a-f]{10}/", "/js/"),
                    "<script src=\"/js/pagina-richiesta.js\" type=\"module\"></script>"))
                    .as("il modulo d'ingresso, che avvia il dettaglio e aggancia il form, è caricato una volta").isEqualTo(1);
            String main = unico(MAIN, pagina);
            assertThat(unico(APERTURA_MAIN, main)).contains("data-richiesta-id=\"" + id + "\"")
                    .contains("data-stato=\"" + partenza.stato + "\"");
            assertThat(main).as("il dialog e la voce che lo apre stanno dentro main#contenuto")
                    .contains("id=\"dialogo-annullamento\"").contains("id=\"form-annullamento\"")
                    .contains("id=\"menu-annulla\"");
        }

        @Test
        @DisplayName("Il collegamento per rileggere lo stato riporta alla stessa pratica e alla vista di provenienza")
        void rileggiLoStato() throws Exception {
            UUID id = richiesta(Partenza.PRESA_IN_CARICO, null);

            MvcResult esito = mvc.perform(get(DETTAGLIO, id).param("da", "mie")
                            .with(user(titolare.toString()).roles("OPT")))
                    .andExpect(status().isOk()).andReturn();

            String rileggi = tagDiApertura(sezione(testo(esito)), "a", "annullamento-rileggi");
            assertThat(rileggi).contains("href=\"/richieste/" + id + "?da=mie\"").containsPattern("\\bhidden\\b");
        }
    }

    @Nested
    @DisplayName("La vista annuncia la stessa regola sul motivo che il comando applica")
    class VistaEComandoCoerenti {

        @ParameterizedTest(name = "pratica {0}")
        @EnumSource(Partenza.class)
        @DisplayName("Dove la vista dice facoltativo il comando senza motivo riesce, dove dice obbligatorio riceve 400")
        void stessaRegola(Partenza partenza) throws Exception {
            UUID id = richiesta(partenza, optErogatrice);
            Attore attore = opt(titolare);
            boolean obbligatorio = attributoMotivoObbligatorio(pagina(attore, id));
            assertThat(obbligatorio).isEqualTo(partenza.motivoObbligatorio);

            if (obbligatorio) {
                annulla(attore, id, null)
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.campi.motivo").value("Motivo obbligatorio"));
                assertThat(dati.stato(id)).isEqualTo(partenza.stato);
                assertFormDiAnnullamento(pagina(attore, id), true);
            } else {
                annulla(attore, id, null).andExpect(status().isOk());
                assertThat(dati.stato(id)).isEqualTo("ANNULLATA");
            }
        }

        @Test
        @DisplayName("Percorso completo: facoltativo in Creata, obbligatorio dopo la presa in carico, form assente dopo l'annullamento")
        void percorsoCompleto() throws Exception {
            UUID id = richiesta(Partenza.CREATA, null);
            Attore richiedente = opt(titolare);
            assertFormDiAnnullamento(pagina(richiedente, id), false);

            mvc.perform(post("/api/richieste/{id}/presa-in-carico", id)
                            .with(user(banco.toString()).roles("BANCO")).with(csrf()))
                    .andExpect(status().isOk());
            assertFormDiAnnullamento(pagina(richiedente, id), true);
            assertFormDiAnnullamento(pagina(new Attore(banco, "BANCO"), id), true);

            annulla(richiedente, id, "{\"motivo\":\"Motivo sintetico dal dettaglio\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stato").value("ANNULLATA"));

            assertThat(pagina(richiedente, id)).contains("data-stato=\"ANNULLATA\"")
                    .doesNotContain("id=\"form-annullamento\"");
            assertThat(jdbc.queryForObject("select motivo_annullamento from richieste where id = ?", String.class, id))
                    .isEqualTo("Motivo sintetico dal dettaglio");
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Supporto
    // ---------------------------------------------------------------------------------------------

    private record Attore(UUID id, String ruolo) {}

    private static Attore opt(UUID id) {
        return new Attore(id, "OPT");
    }

    private static Attore operatore(UUID id) {
        return new Attore(id, "OPERATORE");
    }

    private Attore erogatore(Erogatore tipo) {
        return switch (tipo) {
            case OPT -> opt(optErogatrice);
            case OPT_TRAMITE_PROFESSIONISTA -> opt(optTramiteProfessionista);
            case OPERATORE_INTERNO -> operatore(operatoreInterno);
            case OPERATORE_ESTERNO -> operatore(operatoreEsterno);
        };
    }

    /**
     * Pratica della OPT richiedente nello stato indicato. Le pratiche assegnate nascono Prese in
     * carico e passano allo stato finale con un solo aggiornamento, perché i vincoli del database
     * legano lo stato Confermata alla presenza dell'accordo.
     */
    private UUID richiesta(Partenza partenza, UUID erogatore) {
        UUID id = dati.richiesta(titolare, m01, "napoli",
                partenza.assegnata ? "PRESA_IN_CARICO" : partenza.stato, INVIATA_IL);
        if (partenza == Partenza.CONFERMATA) {
            jdbc.update("""
                    update richieste
                       set stato = 'CONFERMATA', erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE',
                           accordo_modalita = 'IN_PRESENZA', accordo_data_ora = ?, accordo_luogo = 'Sede di esempio',
                           accordo_nome_referente = 'Nome', accordo_cognome_referente = 'Cognome',
                           accordo_telefono_referente = '+39 000 0000000'
                     where id = ?
                    """, erogatore, Timestamp.from(DATA_ACCORDO), id);
        } else if (partenza.assegnata) {
            jdbc.update("""
                    update richieste set stato = ?, erogatore_id = ?, erogatore_ambito = 'STESSO_COMUNE'
                     where id = ?
                    """, partenza.stato, erogatore, id);
        }
        return id;
    }

    private void interpella(UUID richiesta, UUID erogatore) throws Exception {
        mvc.perform(post("/api/richieste/{id}/contatti", richiesta).with(user(banco.toString()).roles("BANCO"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"erogatoreId\":\"" + erogatore + "\",\"ambito\":\"STESSO_COMUNE\"}"))
                .andExpect(status().isCreated());
    }

    private ResultActions annulla(Attore attore, UUID richiesta, String corpo)
            throws Exception {
        var comando = post(ANNULLAMENTO, richiesta).with(user(attore.id().toString()).roles(attore.ruolo())).with(csrf());
        if (corpo != null) {
            comando.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
        }
        return mvc.perform(comando);
    }

    private String pagina(Attore attore, UUID richiesta) throws Exception {
        MvcResult esito = mvc.perform(get(DETTAGLIO, richiesta).with(user(attore.id().toString()).roles(attore.ruolo())))
                .andExpect(status().isOk()).andReturn();
        return testo(esito);
    }

    /**
     * Un solo dialog nella pagina, aperto da una sola voce, con il form inviato con POST e i controlli disabilitati
     * finché il JavaScript non aggancia il gestore; il motivo è dichiarato obbligatorio o facoltativo in tre modi
     * coerenti.
     */
    private static void assertFormDiAnnullamento(String pagina, boolean motivoObbligatorio) {
        assertThat(conta(pagina, "id=\"dialogo-annullamento\"")).as("un solo dialog di annullamento").isEqualTo(1);
        assertThat(conta(pagina, "id=\"form-annullamento\"")).as("un solo form di annullamento").isEqualTo(1);
        assertThat(tagDiApertura(pagina, "button", "menu-annulla")).as("la voce che apre il dialog")
                .contains("type=\"button\"");
        String sezione = sezione(pagina);
        assertThat(tagDiApertura(sezione, "dialog", "dialogo-annullamento"))
                .contains("aria-labelledby=\"titolo-annullamento\"");
        assertThat(sezione).contains("Annullare la richiesta?");

        String form = tagDiApertura(sezione, "form", "form-annullamento");
        assertThat(form).contains("method=\"post\"")
                .contains("data-motivo-obbligatorio=\"" + motivoObbligatorio + "\"");
        assertThat(tagDiApertura(sezione, "fieldset", "campi-annullamento")).containsPattern("\\bdisabled\\b");
        String textarea = tagDiApertura(sezione, "textarea", "annullamento-motivo");
        assertThat(textarea).contains("name=\"motivo\"").contains("maxlength=\"500\"").containsPattern("\\bdisabled\\b");
        String pulsante = tagDiApertura(sezione, "button", "annulla-richiesta");
        assertThat(pulsante).contains("type=\"submit\"").containsPattern("\\bdisabled\\b");
        assertThat(sezione).contains("Annulla la richiesta");

        if (motivoObbligatorio) {
            assertThat(textarea).containsPattern("\\brequired\\b");
            assertThat(sezione).contains("(obbligatorio)").doesNotContain("(facoltativo)");
        } else {
            assertThat(textarea).doesNotContainPattern("\\brequired\\b");
            assertThat(sezione).contains("(facoltativo)").doesNotContain("(obbligatorio)");
        }
    }

    private static boolean attributoMotivoObbligatorio(String pagina) {
        String form = tagDiApertura(sezione(pagina), "form", "form-annullamento");
        Matcher valore = Pattern.compile("data-motivo-obbligatorio=\"(true|false)\"").matcher(form);
        assertThat(valore.find()).as("attributo data-motivo-obbligatorio presente").isTrue();
        return Boolean.parseBoolean(valore.group(1));
    }

    private static String sezione(String pagina) {
        String apertura = tagDiApertura(pagina, "dialog", "dialogo-annullamento");
        int inizio = pagina.indexOf(apertura);
        int fine = pagina.indexOf("</dialog>", inizio);
        assertThat(fine).as("dialog di annullamento chiuso").isPositive();
        return pagina.substring(inizio, fine + "</dialog>".length());
    }

    /**
     * Tag di apertura dell'elemento con l'id indicato, cercato senza espressioni regolari: l'id deve
     * comparire una sola volta e appartenere a un elemento del tipo atteso.
     */
    private static String tagDiApertura(String testo, String nome, String id) {
        String attributo = "id=\"" + id + "\"";
        assertThat(conta(testo, attributo)).as("elemento #%s presente una sola volta", id).isEqualTo(1);
        int posizione = testo.indexOf(attributo);
        int inizio = testo.lastIndexOf('<', posizione);
        int fine = testo.indexOf('>', posizione);
        String tag = testo.substring(inizio, fine + 1);
        assertThat(tag).as("#%s è un elemento <%s>", id, nome).startsWith("<" + nome + " ");
        return tag;
    }

    private static String unico(Pattern modello, String testo) {
        Matcher trovato = modello.matcher(testo);
        assertThat(trovato.find()).as("elemento %s presente", modello.pattern()).isTrue();
        String primo = trovato.group();
        assertThat(trovato.find()).as("elemento %s presente una sola volta", modello.pattern()).isFalse();
        return primo;
    }

    private static int conta(String testo, String frammento) {
        int volte = 0;
        for (int da = testo.indexOf(frammento); da >= 0; da = testo.indexOf(frammento, da + 1)) {
            volte++;
        }
        return volte;
    }

    private static String testo(MvcResult esito) throws Exception {
        return esito.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
