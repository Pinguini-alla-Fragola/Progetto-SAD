package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import it.unina.picus.registro.interno.applicazione.RegistroOperazioni;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.registro.web.ClientRegistro.PaginaLetta;
import it.unina.picus.registro.web.ClientRegistro.Sessione;
import it.unina.picus.registro.web.ClientRegistro.VoceLetta;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di integrazione della #376 sulla consultazione del registro da parte del Banco (story #373, criteri 5, 6 e
 * 7): API HTTP con la catena di sicurezza, login reale e PostgreSQL 17.
 *
 * A differenza dei test black box, le voci si scrivono direttamente con il registro dell'applicazione, con istanti
 * scelti dal test: così si verificano i bordi dei giorni di Roma nei filtri sul periodo, i nomi degli account letti
 * dal modulo Utenze, le voci di account non più esistenti o di operazioni tolte dal catalogo e i limiti della
 * paginazione. Il Banco accede prima di preparare le voci, perché anche il suo accesso è un'operazione tracciata.
 */
@IntegrazionePostgresql
@Tag("task-376")
@DisplayName("#376 Consultazione del registro: integrazione su HTTP e PostgreSQL")
class RegistroOperazioniIntegrazioneTest {

    /** 28 marzo 2026, ultimo giorno con l'ora solare prima del cambio della notte del 29. */
    private static final Instant MEZZANOTTE_28_MARZO = Instant.parse("2026-03-27T23:00:00Z");
    private static final Instant MEZZANOTTE_29_MARZO = Instant.parse("2026-03-28T23:00:00Z");
    private static final Instant MEZZANOTTE_30_MARZO = Instant.parse("2026-03-29T22:00:00Z");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private RegistroOperazioni registro;

    private DatiSintetici dati;
    private UUID banco;
    private UUID opt;
    private UUID operatore;
    private Sessione lettore;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco del registro");
        opt = dati.opt("OPT Aurora", "napoli");
        operatore = dati.operatore("Mario Bianchi", "INTERNO_BANCO", "napoli", false);
        lettore = new ClientRegistro(mvc, jdbc, encoder).accedi(banco);
        jdbc.update("delete from registro_operazioni");
    }

    @AfterEach
    void ripristina() {
        jdbc.update("delete from registro_operazioni");
        dati.svuota();
    }

    private void scrivi(Instant istante, String operazione, EsitoOperazione esito, UUID account, RuoloUtente ruolo) {
        registro.registra(new VoceRegistro(istante, operazione, esito, account, ruolo, "198.51.100.23", null));
    }

    @Test
    @DisplayName("Ogni voce arriva con codici e nomi da mostrare: operazione, esito, account, ruolo, IP e risorsa")
    void campiDellaVoce() throws Exception {
        UUID revocata = UUID.randomUUID();
        Instant istante = Instant.parse("2026-12-01T09:30:15.123456Z");
        registro.registra(new VoceRegistro(istante, "OPT_REVOCA", EsitoOperazione.CONFLITTO, banco, RuoloUtente.BANCO,
                "2001:db8::42", revocata.toString()));

        VoceLetta voce = lettore.registro("").prima();

        assertThat(voce).isEqualTo(new VoceLetta(voce.id(), istante, "OPT_REVOCA", "Revoca di un'OPT", "CONFLITTO",
                "In conflitto", banco, "Banco del registro", "BANCO", "Banco", "2001:db8::42", revocata.toString()));
    }

    @Test
    @DisplayName("I nomi degli account sono quelli attuali; un account non più esistente resta senza nome")
    void nomiDegliAccount() throws Exception {
        UUID rimosso = UUID.randomUUID();
        scrivi(Instant.parse("2026-12-01T09:00:00Z"), "ACCESSO", EsitoOperazione.RIUSCITA, opt, RuoloUtente.OPT);
        scrivi(Instant.parse("2026-12-01T10:00:00Z"), "ACCESSO", EsitoOperazione.RIUSCITA, operatore,
                RuoloUtente.OPERATORE);
        scrivi(Instant.parse("2026-12-01T11:00:00Z"), "ACCESSO", EsitoOperazione.RIUSCITA, rimosso, RuoloUtente.OPT);
        scrivi(Instant.parse("2026-12-01T12:00:00Z"), "ACCESSO", EsitoOperazione.NEGATA, null, null);

        PaginaLetta pagina = lettore.registro("");

        assertThat(pagina.voci()).extracting(VoceLetta::nomeAccount)
                .containsExactly(null, null, "Mario Bianchi", "OPT Aurora");
        assertThat(pagina.voci()).extracting(VoceLetta::accountId).containsExactly(null, rimosso, operatore, opt);
        assertThat(pagina.voci()).extracting(VoceLetta::etichettaRuolo)
                .containsExactly(null, "OPT", "Operatore", "OPT");
    }

    @Test
    @DisplayName("Una voce storica di un'operazione tolta dal catalogo ha un nome di ripiego, mai il codice tecnico")
    void operazioneRitirata() throws Exception {
        scrivi(Instant.parse("2026-12-01T09:00:00Z"), "OPERAZIONE_DISMESSA", EsitoOperazione.RIUSCITA, banco,
                RuoloUtente.BANCO);

        VoceLetta voce = lettore.registro("").prima();

        assertThat(voce.operazione()).isEqualTo("OPERAZIONE_DISMESSA");
        assertThat(voce.etichettaOperazione()).isEqualTo("Operazione non più prevista");
    }

    @Test
    @DisplayName("Il periodo è fatto di giorni interi di Roma, primo e ultimo compresi, anche col cambio dell'ora")
    void periodoInGiorniDiRoma() throws Exception {
        scrivi(MEZZANOTTE_28_MARZO.minusNanos(1000), "ACCESSO", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(MEZZANOTTE_28_MARZO, "USCITA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(MEZZANOTTE_29_MARZO.minusNanos(1000), "OPT_REVOCA", EsitoOperazione.RIUSCITA, banco,
                RuoloUtente.BANCO);
        scrivi(MEZZANOTTE_29_MARZO, "OPT_CREAZIONE", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(MEZZANOTTE_30_MARZO.minusNanos(1000), "OPERATORE_CREAZIONE", EsitoOperazione.RIUSCITA, banco,
                RuoloUtente.BANCO);
        scrivi(MEZZANOTTE_30_MARZO, "OPERATORE_REVOCA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);

        assertThat(lettore.registro("dal=2026-03-28&al=2026-03-28").voci()).extracting(VoceLetta::operazione)
                .containsExactly("OPT_REVOCA", "USCITA");
        assertThat(lettore.registro("dal=2026-03-29&al=2026-03-29").voci()).extracting(VoceLetta::operazione)
                .containsExactly("OPERATORE_CREAZIONE", "OPT_CREAZIONE");
        assertThat(lettore.registro("dal=2026-03-28&al=2026-03-29").totale()).isEqualTo(4);
        assertThat(lettore.registro("al=2026-03-27").voci()).extracting(VoceLetta::operazione)
                .containsExactly("ACCESSO");
        assertThat(lettore.registro("dal=2026-03-30").voci()).extracting(VoceLetta::operazione)
                .containsExactly("OPERATORE_REVOCA");
    }

    @Test
    @DisplayName("Gruppo e operazione si combinano; un'operazione di un altro gruppo non trova nulla")
    void gruppoEOperazione() throws Exception {
        Instant ora = Instant.parse("2026-12-01T09:00:00Z");
        scrivi(ora, "ACCESSO", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(ora.plusSeconds(1), "USCITA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(ora.plusSeconds(2), "OPT_REVOCA", EsitoOperazione.NEGATA, opt, RuoloUtente.OPT);
        scrivi(ora.plusSeconds(3), "IMPOSTAZIONI_PRIVACY", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);

        assertThat(lettore.registro("gruppo=ACCESSI").totale()).isEqualTo(2);
        assertThat(lettore.registro("gruppo=UTENZE").totale()).isEqualTo(1);
        assertThat(lettore.registro("gruppo=IMPOSTAZIONI").voci()).extracting(VoceLetta::operazione)
                .containsExactly("IMPOSTAZIONI_PRIVACY");
        assertThat(lettore.registro("gruppo=ACCESSI&operazione=USCITA").voci()).extracting(VoceLetta::operazione)
                .containsExactly("USCITA");
        assertThat(lettore.registro("gruppo=UTENZE&operazione=USCITA").totale()).isZero();
        assertThat(lettore.registro("gruppo=MONITORAGGIO").totale()).isZero();
    }

    @Test
    @DisplayName("«Non riuscite» raccoglie negate, non valide, in conflitto ed errori")
    void nonRiuscite() throws Exception {
        Instant ora = Instant.parse("2026-12-01T09:00:00Z");
        int secondi = 0;
        for (EsitoOperazione esito : EsitoOperazione.values()) {
            scrivi(ora.plusSeconds(secondi++), "OPT_REVOCA", esito, banco, RuoloUtente.BANCO);
        }

        assertThat(lettore.registro("esito=NON_RIUSCITE").voci()).extracting(VoceLetta::esito)
                .containsExactly("ERRORE", "CONFLITTO", "NON_VALIDA", "NEGATA");
        assertThat(lettore.registro("esito=riuscita").voci()).extracting(VoceLetta::esito)
                .containsExactly("RIUSCITA");
    }

    @Test
    @DisplayName("Con 25 voci: 20 per pagina in modo predefinito, 100 al massimo, pagine successive senza ripetizioni")
    void paginazione() throws Exception {
        Instant ora = Instant.parse("2026-12-01T09:00:00Z");
        for (int i = 0; i < 25; i++) {
            scrivi(ora.plusSeconds(i), "ACCESSO", EsitoOperazione.NEGATA, null, null);
        }

        PaginaLetta predefinita = lettore.registro("");
        PaginaLetta seconda = lettore.registro("pagina=1");
        PaginaLetta massima = lettore.registro("dimensione=100");
        PaginaLetta minima = lettore.registro("dimensione=1&pagina=24");
        PaginaLetta oltre = lettore.registro("dimensione=1&pagina=25");

        assertThat(predefinita.dimensione()).isEqualTo(20);
        assertThat(predefinita.voci()).hasSize(20);
        assertThat(predefinita.totale()).isEqualTo(25);
        assertThat(seconda.voci()).hasSize(5);
        assertThat(seconda.prima().istante()).isEqualTo(ora.plusSeconds(4));
        assertThat(massima.voci()).hasSize(25);
        assertThat(minima.voci()).singleElement().extracting(VoceLetta::istante).isEqualTo(ora);
        assertThat(oltre.voci()).isEmpty();
        assertThat(oltre.totale()).isEqualTo(25);
    }

    @ParameterizedTest(name = "{0}={1}")
    @CsvSource({"dimensione, 0", "dimensione, 101", "dimensione, -1", "pagina, -1", "pagina, uno",
        "dal, 2026-02-30", "al, 30/03/2026", "gruppo, AMMINISTRAZIONE", "operazione, CANCELLA_TUTTO",
        "esito, CANCELLATA", "ruolo, ADMIN", "account, non-un-uuid"})
    @DisplayName("Un parametro non ammesso riceve 400 sul proprio campo")
    void parametriNonAmmessi(String nome, String valore) throws Exception {
        lettore.esegui(get(ClientRegistro.VOCI).param(nome, valore).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi." + nome).isString());
    }

    @Test
    @DisplayName("Una data finale prima di quella iniziale riceve 400 sul campo «al»")
    void periodoRovesciato() throws Exception {
        lettore.esegui(get(ClientRegistro.VOCI).param("dal", "2026-12-10").param("al", "2026-12-01")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi.al").value("La data finale precede quella iniziale"));
    }

    @Test
    @DisplayName("Il catalogo elenca solo operazioni dichiarate, ognuna con un nome, e il periodo di conservazione")
    void catalogo() throws Exception {
        lettore.esegui(get(ClientRegistro.CATALOGO).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gruppi[?(@.codice == 'ACCESSI')].operazioni[*].codice")
                        .value(hasItems("ACCESSO", "USCITA", "RECUPERO_PASSWORD_RICHIESTA")))
                .andExpect(jsonPath("$.gruppi[*].operazioni[*].etichetta")
                        .value(everyItem(not(
                                emptyOrNullString()))))
                .andExpect(jsonPath("$.esiti.length()").value(5))
                .andExpect(jsonPath("$.ruoli.length()").value(3))
                .andExpect(jsonPath("$.conservazioneMesi").value(6));
    }

    @Test
    @DisplayName("Leggere il registro non crea voci: le consultazioni non sono operazioni tracciate")
    void letturaNonTracciata() throws Exception {
        lettore.registro("");
        lettore.registro("esito=NON_RIUSCITE");
        lettore.esegui(get(ClientRegistro.CATALOGO)).andExpect(status().isOk());

        assertThat(lettore.registro("").totale()).isZero();
    }
}