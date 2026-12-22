package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.shared.AttesaLock;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Il limite dei tentativi in sospeso di un account vale anche quando più richieste arrivano insieme: il conteggio che
 * decide si fa con il blocco dell'account, dopo la lettura del documento.
 */
@IntegrazionePostgresql
@DisplayName("Assistenti AI: limite dei tentativi in sospeso anche con richieste contemporanee")
class TentativiCollegamentoPostgresTest {

    /** Più lungo dell'attesa del lock, così la prima transazione non si arrende mentre il test controlla la coda. */
    private static final long ATTESA_SECONDI = AttesaLock.TIMEOUT.toSeconds() + 10;
    private static final Instant IERI = Instant.parse("2026-12-20T09:00:00Z");

    @Autowired
    private ServizioImpostazioniAssistenti impostazioni;

    @Autowired
    private DocumentiCustoditi custoditi;

    @Autowired
    private TransactionTemplate transazioni;

    @Autowired
    private JdbcTemplate jdbc;

    private final ExecutorService esecutore = Executors.newFixedThreadPool(2);
    private IdentitaAutenticata attore;

    @BeforeEach
    void prepara() {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        attore = new IdentitaAutenticata(dati.opt("OPT di prova", "napoli"), RuoloUtente.OPT);
    }

    @AfterEach
    void chiudi() {
        esecutore.shutdownNow();
    }

    @Test
    @DisplayName("Con quattro tentativi in sospeso, due nuovi domini che superano insieme il primo controllo ne lasciano cinque")
    void dueNuoviDominiInsieme() throws Exception {
        inSospeso(4);
        CyclicBarrier lettiInsieme = new CyclicBarrier(2);
        // Il documento si legge dopo il primo controllo: qui i due tentativi si aspettano, poi vanno a registrare.
        ServizioClientAssistenti client = client(indirizzo -> {
            attendi(lettiInsieme);
            return documento(indirizzo);
        });

        Future<EsitoTentativo> primo = esecutore.submit(() -> client.registraTentativo(attore, clientId("nuovo-a.example")));
        Future<EsitoTentativo> secondo = esecutore.submit(() -> client.registraTentativo(attore, clientId("nuovo-b.example")));
        assertThat(List.of(primo.get(ATTESA_SECONDI, TimeUnit.SECONDS), secondo.get(ATTESA_SECONDI, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(EsitoTentativo.REGISTRATO, EsitoTentativo.LIMITE_RAGGIUNTO);

        assertThat(domini()).hasSize(5).contains("sospeso-1.example", "sospeso-4.example")
                .containsAnyOf("nuovo-a.example", "nuovo-b.example");
    }

    @Test
    @DisplayName("Il secondo tentativo aspetta il primo ancora aperto e conta anche quello che ha registrato")
    void ilSecondoAspettaIlPrimo() throws Exception {
        inSospeso(4);
        ServizioClientAssistenti client = client(TentativiCollegamentoPostgresTest::documento);
        CountDownLatch primoRegistrato = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        AtomicInteger processoPrimo = new AtomicInteger();

        Future<?> primo = esecutore.submit(() -> transazioni.executeWithoutResult(stato -> {
            impostazioni.registraTentativo(attore, "nuovo-a.example", "Assistente di prova");
            processoPrimo.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
            primoRegistrato.countDown();
            attendi(rilascia);
        }));
        Future<EsitoTentativo> secondo;
        try {
            assertThat(primoRegistrato.await(ATTESA_SECONDI, TimeUnit.SECONDS)).as("il primo ha registrato").isTrue();
            secondo = esecutore.submit(() -> client.registraTentativo(attore, clientId("nuovo-b.example")));
            AttesaLock.attendiIstruzioneInCoda(jdbc, processoPrimo.get(), "blocco dei tentativi dell'account",
                    istruzione -> istruzione.contains("pg_advisory_xact_lock"));
        } finally {
            rilascia.countDown();
        }
        primo.get(ATTESA_SECONDI, TimeUnit.SECONDS);
        assertThat(secondo.get(ATTESA_SECONDI, TimeUnit.SECONDS)).isEqualTo(EsitoTentativo.LIMITE_RAGGIUNTO);

        assertThat(domini()).hasSize(5).contains("nuovo-a.example").doesNotContain("nuovo-b.example");
    }

    @Test
    @DisplayName("Un dominio già in sospeso si aggiorna anche a limite pieno o superato")
    void dominioGiaPresente() {
        ServizioClientAssistenti client = client(TentativiCollegamentoPostgresTest::documento);
        for (int presenti : List.of(5, 7)) {
            jdbc.update("delete from agenti_tentativi");
            inSospeso(presenti);

            assertThat(client.registraTentativo(attore, clientId("sospeso-1.example")))
                    .isEqualTo(EsitoTentativo.REGISTRATO);

            assertThat(domini()).hasSize(presenti);
            assertThat(jdbc.queryForObject("select tentato_il from agenti_tentativi where host = 'sospeso-1.example'",
                    Timestamp.class).toInstant()).as("con %d tentativi in sospeso", presenti).isAfter(IERI);
        }
    }

    @Test
    @DisplayName("Un indirizzo che non è quello di un documento non lascia tentativi")
    void indirizzoNonValido() {
        ServizioClientAssistenti client = client(TentativiCollegamentoPostgresTest::documento);

        assertThat(client.registraTentativo(attore, "http://nuovo.example/client.json"))
                .isEqualTo(EsitoTentativo.INDIRIZZO_NON_VALIDO);
        assertThat(domini()).isEmpty();
    }

    private ServizioClientAssistenti client(Function<URI, DocumentoClient> lettura) {
        return new ServizioClientAssistenti((indirizzo, ammessi) -> lettura.apply(indirizzo), custoditi, impostazioni,
                Clock.systemUTC());
    }

    private void inSospeso(int quanti) {
        for (int i = 1; i <= quanti; i++) {
            jdbc.update("""
                    insert into agenti_tentativi (id, host, account_id, ruolo, tentato_il)
                    values (?, ?, ?, 'OPT', ?)
                    """, UUID.randomUUID(), "sospeso-" + i + ".example", attore.accountId(), Timestamp.from(IERI));
        }
    }

    private List<String> domini() {
        return jdbc.queryForList("select host from agenti_tentativi where account_id = ? and deciso_il is null",
                String.class, attore.accountId());
    }

    private static DocumentoClient documento(URI indirizzo) {
        return new DocumentoClient(indirizzo, "Assistente di prova",
                List.of("https://" + indirizzo.getHost() + "/callback"));
    }

    private static String clientId(String host) {
        return "https://" + host + "/client.json";
    }

    private static void attendi(CyclicBarrier barriera) {
        try {
            barriera.await(ATTESA_SECONDI, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (Exception e) {
            throw new IllegalStateException("I due tentativi non hanno letto il documento insieme", e);
        }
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
