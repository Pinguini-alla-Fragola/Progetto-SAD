package it.unina.picus.registro.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.registro.RegistroDiProva;
import it.unina.picus.registro.interno.applicazione.ArchivioRegistro;
import it.unina.picus.registro.interno.applicazione.ArchivioRegistro.VoceArchiviata;
import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di integrazione della #376 sull'archivio del registro su PostgreSQL 17 (story #373, criteri 1, 5 e 7).
 *
 * Le voci si scrivono con l'archivio dell'applicazione e si confrontano con quelle lette, con istanti scelti dal
 * test. Si verificano: la voce conservata com'è al microsecondo, l'ordine dalla più recente, ogni filtro da solo e
 * insieme, la paginazione con il conteggio, l'eliminazione a lotti delle voci scadute e i vincoli della migrazione
 * V55, che impediscono di modificare una voce anche fuori dall'applicazione.
 */
@IntegrazionePostgresql
@Tag("integrazione")
@Tag("task-376")
@DisplayName("#376 Archivio del registro su PostgreSQL")
class ArchivioRegistroJdbcIntegrazioneTest {

    private static final UUID BANCO = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID OPT = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID OPERATORE = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final Paginazione TUTTE = new Paginazione(0, 100);
    private static final String INSERIMENTO =
        "insert into registro_operazioni (istante, operazione, esito, ruolo) values (now(), ?, ?, ?)";

    @Autowired
    private ArchivioRegistro archivio;
    @Autowired
    private JdbcTemplate jdbc;
    /** Orologio dell'applicazione (ConfigurazioneTempo), non quelli di prova di altre suite. */
    @Autowired
    @Qualifier("clock")
    private Clock clock;

    /**
     * Istante di partenza delle voci: ieri, con i microsecondi, così le voci restano nel periodo di conservazione e
     * la pulizia pianificata dell'applicazione non le tocca durante il test.
     */
    private Instant t0;

    @BeforeEach
    void prepara() {
        RegistroDiProva.svuota(jdbc);
        t0 = clock.instant().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).plusNanos(123_456_000);
    }

    private VoceRegistro aggiungi(int minuti, String operazione, EsitoOperazione esito, UUID account,
                                  RuoloUtente ruolo) {
        VoceRegistro voce = new VoceRegistro(t0.plusSeconds(60L * minuti), operazione, esito, account, ruolo,
            "198.51.100." + (minuti % 250 + 1), null);
        archivio.aggiungi(voce);
        return voce;
    }

    /** Sei voci in sei minuti diversi: tre accessi, una revoca, un invio di richiesta e un blocco. */
    private void scenario() {
        aggiungi(0, "ACCESSO", EsitoOperazione.RIUSCITA, BANCO, RuoloUtente.BANCO);
        aggiungi(1, "ACCESSO", EsitoOperazione.NEGATA, null, null);
        aggiungi(2, "ACCESSO", EsitoOperazione.RIUSCITA, OPT, RuoloUtente.OPT);
        aggiungi(3, "OPT_REVOCA", EsitoOperazione.NEGATA, OPT, RuoloUtente.OPT);
        aggiungi(4, "RICHIESTA_INVIO", EsitoOperazione.CONFLITTO, OPERATORE, RuoloUtente.OPERATORE);
        aggiungi(5, "IMPOSTAZIONI_BLOCCO", EsitoOperazione.RIUSCITA, BANCO, RuoloUtente.BANCO);
    }

    private List<String> operazioni(FiltroRegistro filtro) {
        return archivio.cerca(filtro, TUTTE).stream().map(v -> v.voce().operazione()).toList();
    }

    @Test
    @DisplayName("Una voce si rilegge identica: istante al microsecondo, esito, account, ruolo, IP e risorsa")
    void voceConservata() {
        VoceRegistro voce = new VoceRegistro(t0, "OPT_REVOCA", EsitoOperazione.CONFLITTO, OPT, RuoloUtente.OPT,
            "2001:db8::42", "7a1f0c52-3a5e-4b8c-9d21-0f6e2b1c4d55");
        archivio.aggiungi(voce);

        List<VoceArchiviata> lette = archivio.cerca(FiltroRegistro.TUTTO, TUTTE);

        assertThat(lette).singleElement().satisfies(letta -> {
            assertThat(letta.voce()).isEqualTo(voce);
            assertThat(letta.id()).isPositive();
        });
    }

    @Test
    @DisplayName("Una voce senza account, ruolo, IP né risorsa resta senza: nessun valore inventato")
    void voceMinima() {
        VoceRegistro voce = new VoceRegistro(t0, "ACCESSO", EsitoOperazione.NEGATA, null, null, null, null);
        archivio.aggiungi(voce);

        assertThat(archivio.cerca(FiltroRegistro.TUTTO, TUTTE)).singleElement()
            .satisfies(letta -> assertThat(letta.voce()).isEqualTo(voce));
    }

    @Test
    @DisplayName("Le voci si leggono dalla più recente; a parità di istante prima l'ultima scritta")
    void ordine() {
        scenario();
        Instant stesso = t0.plusSeconds(600);
        archivio.aggiungi(new VoceRegistro(stesso, "USCITA", EsitoOperazione.RIUSCITA, BANCO, RuoloUtente.BANCO,
            null, null));
        archivio.aggiungi(new VoceRegistro(stesso, "ACCESSO", EsitoOperazione.RIUSCITA, BANCO, RuoloUtente.BANCO,
            null, null));

        assertThat(operazioni(FiltroRegistro.TUTTO)).containsExactly("ACCESSO", "USCITA", "IMPOSTAZIONI_BLOCCO",
            "RICHIESTA_INVIO", "OPT_REVOCA", "ACCESSO", "ACCESSO", "ACCESSO");
        List<VoceArchiviata> lette = archivio.cerca(FiltroRegistro.TUTTO, TUTTE);
        assertThat(lette.get(0).id()).isGreaterThan(lette.get(1).id());
    }

    @Test
    @DisplayName("Il periodo comprende l'inizio ed esclude la fine")
    void periodo() {
        scenario();
        Instant minuto2 = t0.plusSeconds(120);
        Instant minuto4 = t0.plusSeconds(240);

        assertThat(operazioni(new FiltroRegistro(minuto2, minuto4, null, null, null, null))).as("dal 2 al 4")
            .containsExactly("OPT_REVOCA", "ACCESSO");
        assertThat(operazioni(new FiltroRegistro(minuto4, null, null, null, null, null))).as("dal 4")
            .containsExactly("IMPOSTAZIONI_BLOCCO", "RICHIESTA_INVIO");
        assertThat(operazioni(new FiltroRegistro(null, minuto2, null, null, null, null))).as("fino al 2 escluso")
            .containsExactly("ACCESSO", "ACCESSO");
        assertThat(operazioni(new FiltroRegistro(minuto2, minuto2.plusNanos(1000), null, null, null, null)))
            .as("un microsecondo").containsExactly("ACCESSO");
    }

    @Test
    @DisplayName("Operazioni, esiti, ruolo e account filtrano da soli e insieme")
    void filtri() {
        scenario();

        assertThat(operazioni(new FiltroRegistro(null, null, Set.of("ACCESSO", "OPT_REVOCA"), null, null, null)))
            .as("operazioni").containsExactly("OPT_REVOCA", "ACCESSO", "ACCESSO", "ACCESSO");
        assertThat(operazioni(new FiltroRegistro(null, null, null,
            EnumSet.complementOf(EnumSet.of(EsitoOperazione.RIUSCITA)), null, null)))
            .as("esiti").containsExactly("RICHIESTA_INVIO", "OPT_REVOCA", "ACCESSO");
        assertThat(operazioni(new FiltroRegistro(null, null, null, null, RuoloUtente.BANCO, null)))
            .as("ruolo").containsExactly("IMPOSTAZIONI_BLOCCO", "ACCESSO");
        assertThat(operazioni(new FiltroRegistro(null, null, null, null, null, OPT)))
            .as("account").containsExactly("OPT_REVOCA", "ACCESSO");
        assertThat(operazioni(new FiltroRegistro(null, null, Set.of("ACCESSO"), EnumSet.of(EsitoOperazione.RIUSCITA),
            RuoloUtente.OPT, OPT))).as("tutti insieme").containsExactly("ACCESSO");
        assertThat(operazioni(new FiltroRegistro(null, null, Set.of("ACCESSO"), null, RuoloUtente.OPERATORE, null)))
            .as("nessuna voce che li rispetta tutti").isEmpty();
    }

    @Test
    @DisplayName("Il conteggio rispetta gli stessi filtri della ricerca")
    void conteggio() {
        scenario();

        assertThat(archivio.conta(FiltroRegistro.TUTTO)).as("tutte").isEqualTo(6);
        assertThat(archivio.conta(new FiltroRegistro(null, null, Set.of("ACCESSO"), null, null, null)))
            .as("operazione").isEqualTo(3);
        assertThat(archivio.conta(new FiltroRegistro(null, null, null, EnumSet.of(EsitoOperazione.NEGATA), null,
            null))).as("esito").isEqualTo(2);
        assertThat(archivio.conta(new FiltroRegistro(t0.plusSeconds(3600), null, null, null, null, null)))
            .as("periodo senza voci").isZero();
    }

    @Test
    @DisplayName("Le pagine si susseguono senza salti né ripetizioni; oltre l'ultima la pagina è vuota")
    void paginazione() {
        scenario();
        Paginazione prima = new Paginazione(0, 4);
        Paginazione seconda = new Paginazione(1, 4);
        Paginazione oltre = new Paginazione(2, 4);

        List<VoceArchiviata> uno = archivio.cerca(FiltroRegistro.TUTTO, prima);
        List<VoceArchiviata> due = archivio.cerca(FiltroRegistro.TUTTO, seconda);

        assertThat(uno).hasSize(4);
        assertThat(due).hasSize(2);
        assertThat(archivio.cerca(FiltroRegistro.TUTTO, oltre)).isEmpty();
        assertThat(uno.getLast().voce().istante()).isAfter(due.getFirst().voce().istante());
        assertThat(uno).extracting(VoceArchiviata::id).doesNotContainAnyElementsOf(
            due.stream().map(VoceArchiviata::id).toList());
    }

    @Test
    @DisplayName("L'eliminazione toglie solo le voci prima del limite, dalle più vecchie e al più un lotto")
    void eliminazioneALotti() {
        scenario();
        Instant limite = t0.plusSeconds(180);

        assertThat(archivio.eliminaPrimaDi(limite, 2)).isEqualTo(2);
        assertThat(operazioni(FiltroRegistro.TUTTO)).containsExactly("IMPOSTAZIONI_BLOCCO", "RICHIESTA_INVIO",
            "OPT_REVOCA", "ACCESSO");
        assertThat(archivio.cerca(FiltroRegistro.TUTTO, TUTTE).getLast().voce().accountId()).isEqualTo(OPT);

        assertThat(archivio.eliminaPrimaDi(limite, 2)).isEqualTo(1);
        assertThat(archivio.eliminaPrimaDi(limite, 2)).isZero();
        assertThat(operazioni(FiltroRegistro.TUTTO)).containsExactly("IMPOSTAZIONI_BLOCCO", "RICHIESTA_INVIO",
            "OPT_REVOCA");
    }

    @Test
    @DisplayName("Una voce all'istante esatto del limite resta")
    void limiteCompreso() {
        aggiungi(0, "ACCESSO", EsitoOperazione.RIUSCITA, BANCO, RuoloUtente.BANCO);

        assertThat(archivio.eliminaPrimaDi(t0, 10)).isZero();
        assertThat(archivio.eliminaPrimaDi(t0.plusNanos(1000), 10)).isEqualTo(1);
    }

    @Test
    @DisplayName("Nessuna voce si modifica, nemmeno con SQL diretto: il trigger della V55 lo impedisce")
    void vociImmutabili() {
        scenario();
        List<VoceArchiviata> prima = archivio.cerca(FiltroRegistro.TUTTO, TUTTE);

        assertThatThrownBy(() -> jdbc.update("update registro_operazioni set esito = 'RIUSCITA'"))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("non si modificano");
        assertThatThrownBy(() -> jdbc.update("update registro_operazioni set indirizzo_ip = null where id = ?",
            prima.getFirst().id())).isInstanceOf(DataAccessException.class);

        assertThat(archivio.cerca(FiltroRegistro.TUTTO, TUTTE)).isEqualTo(prima);
    }

    @ParameterizedTest(name = "operazione {0}, esito {1}, ruolo {2}")
    @CsvSource(nullValues = "-", value = {"accesso, RIUSCITA, -", "ACCESSO, CANCELLATA, -", "ACCESSO, RIUSCITA, ADMIN"})
    @DisplayName("I vincoli della tabella rifiutano operazioni, esiti e ruoli che il registro non conosce")
    void vincoli(String operazione, String esito, String ruolo) {
        assertThatThrownBy(() -> jdbc.update(INSERIMENTO, operazione, esito, ruolo))
            .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("I vincoli della tabella ammettono una voce scritta con valori noti anche fuori dall'applicazione")
    void vincoliRispettati() {
        assertThat(jdbc.update(INSERIMENTO, "ACCESSO", "RIUSCITA", "OPT")).isEqualTo(1);
    }
}
