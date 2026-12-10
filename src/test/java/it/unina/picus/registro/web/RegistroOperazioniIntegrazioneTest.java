package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.registro.RegistroDiProva;
import it.unina.picus.registro.interno.applicazione.RegistroOperazioni;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.PeriodoDiConservazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.registro.web.ClientRegistro.PaginaLetta;
import it.unina.picus.registro.web.ClientRegistro.Sessione;
import it.unina.picus.registro.web.ClientRegistro.VoceLetta;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.web.LimitatoreAccessiDiProva;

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
@Tag("integrazione")
@Tag("task-376")
@DisplayName("#376 Consultazione del registro: integrazione su HTTP e PostgreSQL")
class RegistroOperazioniIntegrazioneTest {

    /** Account che non esiste più nel modulo Utenze. */
    private static final UUID RIMOSSO = UUID.fromString("00000000-0000-4000-8000-0000000000ff");
    private static final String RISORSA = "5e6f7a8b-9c0d-4e1f-a2b3-c4d5e6f7a8b9";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private RegistroOperazioni registro;
    @Autowired
    private PeriodoDiConservazione periodo;
    /** Orologio dell'applicazione (ConfigurazioneTempo), non quelli di prova di altre suite. */
    @Autowired
    @Qualifier("clock")
    private Clock clock;
    @Autowired
    private ApplicationContext contesto;

    private DatiSintetici dati;
    private UUID banco;
    private UUID opt;
    private UUID operatore;
    private Sessione lettore;
    /** Ieri alla stessa ora, al microsecondo: dentro il periodo di conservazione in ogni momento dell'anno. */
    private Instant ieri;

    @BeforeEach
    void prepara() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        LimitatoreAccessiDiProva.azzera(contesto);
        banco = dati.banco("Banco del registro");
        opt = dati.opt("OPT Aurora", "napoli");
        operatore = dati.operatore("Mario Bianchi", "INTERNO_BANCO", "napoli", false);
        lettore = new ClientRegistro(mvc, jdbc, encoder).accedi(banco);
        RegistroDiProva.svuota(jdbc);
        ieri = clock.instant().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS);
    }

    private void scrivi(Instant istante, String operazione, EsitoOperazione esito, UUID account, RuoloUtente ruolo) {
        registro.registra(new VoceRegistro(istante, operazione, esito, account, ruolo, "198.51.100.23", null));
    }

    private List<String> operazioni(String parametri) throws Exception {
        return lettore.registro(parametri).voci().stream().map(VoceLetta::operazione).toList();
    }

    @Test
    @DisplayName("Ogni voce arriva con codici e nomi da mostrare: operazione, esito, account, ruolo, IP e risorsa")
    void campiDellaVoce() throws Exception {
        registro.registra(new VoceRegistro(ieri, "OPT_REVOCA", EsitoOperazione.CONFLITTO, banco, RuoloUtente.BANCO,
            "2001:db8::42", RISORSA));

        VoceLetta voce = lettore.registro("").prima();

        assertThat(voce).isEqualTo(new VoceLetta(voce.id(), ieri, "OPT_REVOCA", "Revoca di un'OPT", "CONFLITTO",
            "In conflitto", banco, "Banco del registro", "BANCO", "Banco", "2001:db8::42", RISORSA));
    }

    @Test
    @DisplayName("I nomi degli account sono quelli attuali; un account non più esistente resta senza nome")
    void nomiDegliAccount() throws Exception {
        scrivi(ieri, "ACCESSO", EsitoOperazione.RIUSCITA, opt, RuoloUtente.OPT);
        scrivi(ieri.plusSeconds(3600), "ACCESSO", EsitoOperazione.RIUSCITA, operatore,
            RuoloUtente.OPERATORE);
        scrivi(ieri.plusSeconds(7200), "ACCESSO", EsitoOperazione.RIUSCITA, RIMOSSO, RuoloUtente.OPT);
        scrivi(ieri.plusSeconds(10800), "ACCESSO", EsitoOperazione.NEGATA, null, null);

        PaginaLetta pagina = lettore.registro("");

        assertThat(pagina.voci())
            .extracting(VoceLetta::accountId, VoceLetta::nomeAccount, VoceLetta::etichettaRuolo)
            .containsExactly(
                tuple(null, null, null),
                tuple(RIMOSSO, null, "OPT"),
                tuple(operatore, "Mario Bianchi", "Operatore"),
                tuple(opt, "OPT Aurora", "OPT"));
    }

    @Test
    @DisplayName("Una voce storica di un'operazione tolta dal catalogo ha un nome di ripiego, mai il codice tecnico")
    void operazioneRitirata() throws Exception {
        scrivi(ieri, "OPERAZIONE_DISMESSA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);

        assertThat(lettore.registro("").prima())
            .extracting(VoceLetta::operazione, VoceLetta::etichettaOperazione)
            .containsExactly("OPERAZIONE_DISMESSA", "Operazione non più prevista");
    }

    @Test
    @DisplayName("Il periodo è fatto di giorni interi di Roma, primo e ultimo compresi, ai bordi della mezzanotte")
    void periodoInGiorniDiRoma() throws Exception {
        // Tre giorni consecutivi che finiscono ieri, sempre dentro il periodo di conservazione: il cambio dell'ora
        // nei limiti dei giorni è già coperto da CriteriRegistroTest.cambioDellOra.
        LocalDate terzo = LocalDate.ofInstant(clock.instant(), OraDiRoma.FUSO).minusDays(1);
        LocalDate secondo = terzo.minusDays(1);
        LocalDate primo = secondo.minusDays(1);
        Instant inizioSecondo = secondo.atStartOfDay(OraDiRoma.FUSO).toInstant();
        Instant inizioTerzo = terzo.atStartOfDay(OraDiRoma.FUSO).toInstant();
        Instant inizioOggi = terzo.plusDays(1).atStartOfDay(OraDiRoma.FUSO).toInstant();
        scrivi(inizioSecondo.minusNanos(1000), "ACCESSO", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(inizioSecondo, "USCITA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(inizioTerzo.minusNanos(1000), "OPT_REVOCA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(inizioTerzo, "OPT_CREAZIONE", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(inizioOggi.minusNanos(1000), "OPERATORE_CREAZIONE", EsitoOperazione.RIUSCITA, banco,
            RuoloUtente.BANCO);
        scrivi(inizioOggi, "OPERATORE_REVOCA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);

        assertThat(operazioni("dal=" + secondo + "&al=" + secondo)).as("secondo giorno")
            .containsExactly("OPT_REVOCA", "USCITA");
        assertThat(operazioni("dal=" + terzo + "&al=" + terzo)).as("terzo giorno")
            .containsExactly("OPERATORE_CREAZIONE", "OPT_CREAZIONE");
        assertThat(lettore.registro("dal=" + secondo + "&al=" + terzo).totale()).as("secondo e terzo").isEqualTo(4);
        assertThat(operazioni("al=" + primo)).as("fino al primo").containsExactly("ACCESSO");
        assertThat(operazioni("dal=" + terzo.plusDays(1))).as("da oggi").containsExactly("OPERATORE_REVOCA");
    }

    @Test
    @DisplayName("Gruppo e operazione si combinano; un'operazione di un altro gruppo non trova nulla")
    void gruppoEOperazione() throws Exception {
        scrivi(ieri, "ACCESSO", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(ieri.plusSeconds(1), "USCITA", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);
        scrivi(ieri.plusSeconds(2), "OPT_REVOCA", EsitoOperazione.NEGATA, opt, RuoloUtente.OPT);
        scrivi(ieri.plusSeconds(3), "IMPOSTAZIONI_PRIVACY", EsitoOperazione.RIUSCITA, banco, RuoloUtente.BANCO);

        assertThat(operazioni("gruppo=ACCESSI")).as("accessi").containsExactly("USCITA", "ACCESSO");
        assertThat(operazioni("gruppo=UTENZE")).as("utenze").containsExactly("OPT_REVOCA");
        assertThat(operazioni("gruppo=IMPOSTAZIONI")).as("impostazioni").containsExactly("IMPOSTAZIONI_PRIVACY");
        assertThat(operazioni("gruppo=ACCESSI&operazione=USCITA")).as("operazione del gruppo")
            .containsExactly("USCITA");
        assertThat(operazioni("gruppo=UTENZE&operazione=USCITA")).as("operazione di un altro gruppo").isEmpty();
        assertThat(operazioni("gruppo=MONITORAGGIO")).as("gruppo senza voci").isEmpty();
    }

    @Test
    @DisplayName("«Non riuscite» raccoglie negate, non valide, in conflitto ed errori")
    void nonRiuscite() throws Exception {
        EsitoOperazione[] esiti = EsitoOperazione.values();
        for (int i = 0; i < esiti.length; i++) {
            scrivi(ieri.plusSeconds(i), "OPT_REVOCA", esiti[i], banco, RuoloUtente.BANCO);
        }

        assertThat(lettore.registro("esito=NON_RIUSCITE").voci()).extracting(VoceLetta::esito)
            .containsExactly("ERRORE", "CONFLITTO", "NON_VALIDA", "NEGATA");
        assertThat(lettore.registro("esito=riuscita").voci()).extracting(VoceLetta::esito)
            .containsExactly("RIUSCITA");
    }

    @Test
    @DisplayName("Con 25 voci: 20 per pagina in modo predefinito, 100 al massimo, pagine successive senza ripetizioni")
    void paginazione() throws Exception {
        for (int i = 0; i < 25; i++) {
            scrivi(ieri.plusSeconds(i), "ACCESSO", EsitoOperazione.NEGATA, null, null);
        }

        PaginaLetta predefinita = lettore.registro("");
        PaginaLetta seconda = lettore.registro("pagina=1");
        PaginaLetta massima = lettore.registro("dimensione=100");
        PaginaLetta minima = lettore.registro("dimensione=1&pagina=24");
        PaginaLetta oltre = lettore.registro("dimensione=1&pagina=25");

        assertThat(predefinita).as("pagina predefinita")
            .extracting(PaginaLetta::dimensione, p -> p.voci().size(), PaginaLetta::totale).containsExactly(20, 20, 25L);
        assertThat(seconda.voci()).as("seconda pagina").hasSize(5)
            .first().extracting(VoceLetta::istante).isEqualTo(ieri.plusSeconds(4));
        assertThat(massima.voci()).as("dimensione massima").hasSize(25);
        assertThat(minima.voci()).as("ultima voce con dimensione minima").singleElement()
            .extracting(VoceLetta::istante).isEqualTo(ieri);
        assertThat(oltre).as("oltre l'ultima pagina")
            .extracting(p -> p.voci().size(), PaginaLetta::totale).containsExactly(0, 25L);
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
    @DisplayName("Il catalogo elenca solo operazioni dichiarate, ognuna con un nome, e il periodo di conservazione")
    void catalogo() throws Exception {
        String catalogo = lettore.esegui(get(ClientRegistro.CATALOGO).accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<String> accessi = JsonPath.read(catalogo, "$.gruppi[?(@.codice == 'ACCESSI')].operazioni[*].codice");
        List<String> etichette = JsonPath.read(catalogo, "$.gruppi[*].operazioni[*].etichetta");
        Integer mesi = JsonPath.read(catalogo, "$.conservazioneMesi");
        assertThat(accessi).contains("ACCESSO", "USCITA", "RECUPERO_PASSWORD_RICHIESTA");
        assertThat(etichette).isNotEmpty().allSatisfy(etichetta -> assertThat(etichetta).isNotBlank());
        assertThat(mesi).isEqualTo(periodo.mesi());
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
