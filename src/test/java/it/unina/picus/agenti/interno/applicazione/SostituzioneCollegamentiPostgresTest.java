package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.shared.AttesaLock;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Un collegamento aperto per account e client anche quando due consensi arrivano insieme: la seconda sostituzione
 * aspetta la prima e ne revoca il collegamento, mentre il vincolo del database ferma un inserimento che salta il
 * blocco.
 */
@IntegrazionePostgresql
@DisplayName("Assistenti AI: un collegamento per assistente anche con consensi contemporanei")
class SostituzioneCollegamentiPostgresTest {

    private static final String CLIENT = "https://assistente.example/picus/client.json";
    private static final String ALTRO_CLIENT = "https://assistente.example/picus/altro.json";
    /** Più lungo dell'attesa del lock, così la prima transazione non si arrende mentre il test controlla la coda. */
    private static final long ATTESA_SECONDI = AttesaLock.TIMEOUT.toSeconds() + 10;

    @Autowired
    private ServizioCollegamenti collegamenti;

    @Autowired
    private ArchivioAssistenti archivio;

    @Autowired
    private TransactionTemplate transazioni;

    @Autowired
    private JdbcTemplate jdbc;

    private final ExecutorService esecutore = Executors.newFixedThreadPool(2);
    private UUID account;
    private UUID altroAccount;

    @BeforeEach
    void prepara() {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        account = dati.opt("OPT di prova", "napoli");
        altroAccount = dati.opt("Altra OPT", "napoli");
    }

    @AfterEach
    void chiudi() {
        esecutore.shutdownNow();
    }

    @Test
    @DisplayName("Due sostituzioni sovrapposte lasciano aperto solo l'ultimo collegamento; gli altri restano com'erano")
    void sostituzioniSovrapposte() throws Exception {
        aggiungi(collegamento("altro-client", account, ALTRO_CLIENT));
        aggiungi(collegamento("altro-account", altroAccount, CLIENT));
        CountDownLatch primaInserita = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        AtomicInteger processoPrima = new AtomicInteger();

        Future<?> prima = esecutore.submit(() -> transazioni.executeWithoutResult(stato -> {
            collegamenti.aggiungi(collegamento("primo", account, CLIENT), "rinnovo-primo", Instant.now());
            processoPrima.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
            primaInserita.countDown();
            attendi(rilascia);
        }));
        Future<?> seconda;
        try {
            assertThat(primaInserita.await(ATTESA_SECONDI, TimeUnit.SECONDS)).as("la prima ha inserito").isTrue();
            seconda = esecutore.submit(() -> aggiungi(collegamento("secondo", account, CLIENT)));
            // La seconda deve fermarsi proprio sul blocco della sostituzione mentre la prima è ancora aperta: senza
            // il blocco si fermerebbe sull'inserimento (vincolo univoco) e l'attesa qui fallirebbe.
            AttesaLock.attendiIstruzioneInCoda(jdbc, processoPrima.get(), "blocco della sostituzione",
                    istruzione -> istruzione.contains("pg_advisory_xact_lock"));
        } finally {
            rilascia.countDown();
        }
        prima.get(ATTESA_SECONDI, TimeUnit.SECONDS);
        seconda.get(ATTESA_SECONDI, TimeUnit.SECONDS);

        assertThat(aperti(account, CLIENT)).containsExactly("secondo");
        assertThat(aperti(account, ALTRO_CLIENT)).containsExactly("altro-client");
        assertThat(aperti(altroAccount, CLIENT)).containsExactly("altro-account");
    }

    @Test
    @DisplayName("Il database rifiuta un secondo collegamento aperto per lo stesso account e client")
    void vincoloNelDatabase() {
        aggiungi(collegamento("primo", account, CLIENT));

        assertThatThrownBy(() -> archivio.aggiungi(collegamento("secondo", account, CLIENT), "impronta-secondo",
                Instant.now())).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(aperti(account, CLIENT)).containsExactly("primo");
    }

    private void aggiungi(Collegamento collegamento) {
        collegamenti.aggiungi(collegamento, "rinnovo-" + collegamento.id(), Instant.now());
    }

    private static Collegamento collegamento(String id, UUID account, String client) {
        Instant adesso = Instant.now();
        return new Collegamento(id, account, RuoloUtente.OPT, 0, client, "Assistente di prova",
                Set.of(Ambito.LETTURA), adesso, null, adesso.plus(30, ChronoUnit.DAYS), null);
    }

    private List<String> aperti(UUID account, String client) {
        return jdbc.queryForList("""
                select id from agenti_collegamenti
                where account_id = ? and client_id = ? and revocato_il is null order by id
                """, String.class, account, client);
    }

    private static void attendi(CountDownLatch segnale) {
        try {
            if (!segnale.await(ATTESA_SECONDI, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Barriera non rilasciata in tempo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
