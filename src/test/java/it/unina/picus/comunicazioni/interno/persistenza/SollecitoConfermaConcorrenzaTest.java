package it.unina.picus.comunicazioni.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Promemoria del Banco e conferma di lettura dello stesso destinatario in due transazioni distinte su PostgreSQL, con
 * gli stessi passi dei servizi: blocco dei non confermati, notifica e avviso email nella stessa transazione. In
 * entrambi gli ordini chi ha confermato resta con la notifica letta, e il promemoria non conta né rimette in coda chi
 * ha confermato prima di lui. {@code pg_blocking_pids} assicura che la seconda transazione aspetti davvero la prima.
 * Un promemoria ai soli account scelti blocca solo le loro righe: non aspetta né trattiene le conferme degli altri.
 */
@IntegrazionePostgresql
@DisplayName("Promemoria a chi non ha letto e conferma concorrente su PostgreSQL")
class SollecitoConfermaConcorrenzaTest {

    private static final Instant INVIO = Instant.parse("2026-11-22T08:00:00Z");
    private static final Instant CONFERMA = Instant.parse("2026-11-22T09:00:00Z");
    private static final Instant PROMEMORIA = Instant.parse("2026-11-22T10:00:00Z");

    @Autowired
    private ArchivioComunicazioni archivio;

    @Autowired
    private ArchivioAvvisi notifiche;

    @Autowired
    private CodaAvvisiEmail coda;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transazioni;

    private UUID banco;
    private UUID optA;
    private UUID optB;

    @BeforeEach
    void prepara() {
        svuotaDati();
        var dati = new DatiSintetici(jdbc);
        banco = dati.banco("Banco di prova");
        optA = dati.opt("OPT A", "napoli");
        optB = dati.opt("OPT B", "portici");
    }

    @AfterEach
    void svuotaDati() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Conferma in corso: il promemoria aspetta e lascia letta la notifica di chi ha appena confermato")
    void confermaPrima() throws Exception {
        UUID id = comunicazione();

        var esito = secondaInAttesa(
                () -> conferma(id, optA),
                () -> sollecita(id, null));

        assertThat(esito.prima()).isPresent();
        assertThat(esito.seconda()).isEqualTo(OptionalInt.of(1));
        assertThat(confermata(id, optA)).isTrue();
        assertThat(lettaIl(id, optA)).isEqualTo(CONFERMA);
        assertThat(lettaIl(id, optB)).isNull();
        assertThat(registrataIl(id, optB)).isEqualTo(PROMEMORIA);
        assertThat(email(id, optA)).containsEntry("stato", "INVIATO");
        assertThat(istante(email(id, optA).get("aggiornato_il"))).isEqualTo(INVIO);
        assertThat(istante(email(id, optB).get("aggiornato_il"))).isNotEqualTo(INVIO);
    }

    @Test
    @DisplayName("Promemoria in corso: la conferma aspetta e poi segna letta la notifica appena riattivata")
    void promemoriaPrima() throws Exception {
        UUID id = comunicazione();

        var esito = secondaInAttesa(
                () -> sollecita(id, null),
                () -> conferma(id, optA));

        assertThat(esito.prima()).isEqualTo(OptionalInt.of(2));
        assertThat(esito.seconda()).isPresent();
        assertThat(confermata(id, optA)).isTrue();
        assertThat(registrataIl(id, optA)).isEqualTo(PROMEMORIA);
        assertThat(lettaIl(id, optA)).isEqualTo(CONFERMA);
        assertThat(lettaIl(id, optB)).isNull();
    }

    @Test
    @DisplayName("Promemoria a un solo account: non aspetta la conferma in corso di un altro destinatario")
    void sceltiNonAspettanoGliAltri() throws Exception {
        UUID id = comunicazione();

        var esito = secondaSenzaAttesa(
                () -> conferma(id, optA),
                () -> sollecita(id, Set.of(optB)));

        assertThat(esito.prima()).isPresent();
        assertThat(esito.seconda()).isEqualTo(OptionalInt.of(1));
        assertThat(registrataIl(id, optB)).isEqualTo(PROMEMORIA);
        assertThat(lettaIl(id, optA)).isEqualTo(CONFERMA);
        assertThat(registrataIl(id, optA)).isNotEqualTo(PROMEMORIA);
    }

    @Test
    @DisplayName("Promemoria a un solo account in corso: la conferma di un altro destinatario non aspetta")
    void sceltiNonTrattengonoGliAltri() throws Exception {
        UUID id = comunicazione();

        var esito = secondaSenzaAttesa(
                () -> sollecita(id, Set.of(optB)),
                () -> conferma(id, optA));

        assertThat(esito.prima()).isEqualTo(OptionalInt.of(1));
        assertThat(esito.seconda()).isPresent();
        assertThat(confermata(id, optA)).isTrue();
        assertThat(lettaIl(id, optA)).isEqualTo(CONFERMA);
        assertThat(registrataIl(id, optB)).isEqualTo(PROMEMORIA);
    }

    @Test
    @DisplayName("Promemoria senza account scelti: nessuna riga bloccata e nessuno sollecitato")
    void sceltiVuotiNonBloccano() throws Exception {
        UUID id = comunicazione();

        var esito = secondaSenzaAttesa(
                () -> conferma(id, optA),
                () -> sollecita(id, Set.of()));

        assertThat(esito.seconda()).isEqualTo(OptionalInt.of(0));
        assertThat(registrataIl(id, optB)).isNotEqualTo(PROMEMORIA);
        assertThat(istante(email(id, optB).get("aggiornato_il"))).isEqualTo(INVIO);
    }

    // ------------------------------------------------------------------ supporto

    /** Passi di {@code ServizioSollecitoLettura}, con l'istante del promemoria del test. */
    private OptionalInt sollecita(UUID id, Set<UUID> scelti) {
        var bloccati = archivio.bloccaChiNonHaLetto(id, scelti);
        if (bloccati.isEmpty()) {
            return OptionalInt.empty();
        }
        Set<UUID> destinatari = bloccati.get().destinatari();
        if (destinatari.isEmpty()) {
            return OptionalInt.of(0);
        }
        int sollecitati = notifiche.sollecitaComunicazione(id, destinatari,
                bloccati.get().genere().tipoNotifica(), PROMEMORIA);
        coda.rimettiInCodaNonConfermati(id, destinatari, PROMEMORIA);
        return OptionalInt.of(sollecitati);
    }

    /** Passi di {@code ServizioConfermaRicezione}, con l'istante della conferma del test. */
    private Optional<Instant> conferma(UUID id, UUID destinatario) {
        Optional<Instant> confermata = archivio.registraPrimaConferma(id, destinatario, CONFERMA);
        confermata.ifPresent(istante -> notifiche.segnaLettaComunicazione(id, destinatario, CONFERMA));
        return confermata;
    }

    private record Esito<P, S>(P prima, S seconda) {}

    /**
     * Esegue la prima operazione in una transazione che resta aperta finché la seconda, in un'altra transazione, non
     * risulta in attesa dei suoi lock; poi fa commit e aspetta che anche la seconda finisca.
     */
    private <P, S> Esito<P, S> secondaInAttesa(Callable<P> prima, Callable<S> seconda) throws Exception {
        CountDownLatch primaEseguita = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        AtomicInteger pidPrima = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<P> futuraPrima = pool.submit(() -> new TransactionTemplate(transazioni).execute(stato -> {
                P risultato = chiama(prima);
                pidPrima.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                primaEseguita.countDown();
                attendi(rilascia);
                return risultato;
            }));
            assertThat(primaEseguita.await(10, TimeUnit.SECONDS)).as("la prima transazione deve partire").isTrue();
            Future<S> futuraSeconda = pool.submit(() -> new TransactionTemplate(transazioni)
                    .execute(stato -> chiama(seconda)));
            try {
                attendiBloccata(pidPrima.get());
            } finally {
                rilascia.countDown();
            }
            return new Esito<>(futuraPrima.get(15, TimeUnit.SECONDS), futuraSeconda.get(15, TimeUnit.SECONDS));
        } finally {
            rilascia.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(15, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        }
    }

    /**
     * Esegue la prima operazione in una transazione che resta aperta, e la seconda in un'altra transazione che deve
     * finire prima che la prima faccia commit: se aspettasse i suoi lock il test fallirebbe.
     */
    private <P, S> Esito<P, S> secondaSenzaAttesa(Callable<P> prima, Callable<S> seconda) throws Exception {
        CountDownLatch primaEseguita = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<P> futuraPrima = pool.submit(() -> new TransactionTemplate(transazioni).execute(stato -> {
                P risultato = chiama(prima);
                primaEseguita.countDown();
                attendi(rilascia);
                return risultato;
            }));
            assertThat(primaEseguita.await(10, TimeUnit.SECONDS)).as("la prima transazione deve partire").isTrue();
            Future<S> futuraSeconda = pool.submit(() -> new TransactionTemplate(transazioni)
                    .execute(stato -> chiama(seconda)));
            S risultatoSeconda;
            try {
                risultatoSeconda = futuraSeconda.get(5, TimeUnit.SECONDS);
            } catch (TimeoutException ex) {
                throw new AssertionError("La seconda transazione non doveva aspettare i lock della prima", ex);
            } finally {
                rilascia.countDown();
            }
            return new Esito<>(futuraPrima.get(15, TimeUnit.SECONDS), risultatoSeconda);
        } finally {
            rilascia.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(15, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        }
    }

    private static <T> T chiama(Callable<T> operazione) {
        try {
            return operazione.call();
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void attendi(CountDownLatch segnale) {
        try {
            if (!segnale.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("La prima transazione non è stata rilasciata");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private void attendiBloccata(int pidBloccante) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < limite) {
            Integer inAttesa = jdbc.queryForObject(
                    "select count(*) from pg_stat_activity where ? = any(pg_blocking_pids(pid))",
                    Integer.class, pidBloccante);
            if (inAttesa != null && inAttesa > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError(
                "La seconda transazione doveva aspettare i lock della prima (pid " + pidBloccante + ")");
    }

    /** Comunicazione a due OPT, con le notifiche registrate e gli avvisi email già spediti. */
    private UUID comunicazione() {
        UUID id = UUID.randomUUID();
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> {
            archivio.registra(new NuovaComunicazione(id, banco, "Ritiro di dicembre", "Testo sintetico",
                    TipoDestinatari.GRUPPO_OPT, INVIO, Set.of(optA, optB), List.of(), GenereComunicazione.COMUNICAZIONE));
            notifiche.registraComunicazione(id, Set.of(optA, optB), GenereComunicazione.COMUNICAZIONE.tipoNotifica(),
                    INVIO);
            coda.accoda(id, Set.of(optA, optB), INVIO);
        });
        jdbc.update("""
                update comunicazioni_avvisi_email set stato = 'INVIATO', disponibile_dal = null, prenotazione_id = null,
                       aggiornato_il = ? where comunicazione_id = ?
                """, INVIO.atOffset(ZoneOffset.UTC), id);
        return id;
    }

    private boolean confermata(UUID comunicazione, UUID destinatario) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select confermata_il is not null from comunicazioni_destinatari
                where comunicazione_id = ? and destinatario_id = ?
                """, Boolean.class, comunicazione, destinatario));
    }

    private Instant lettaIl(UUID comunicazione, UUID destinatario) {
        return Optional.ofNullable(jdbc.queryForObject("""
                select letta_il from comunicazioni_avvisi_operativi where comunicazione_id = ? and destinatario_id = ?
                """, OffsetDateTime.class, comunicazione, destinatario)).map(OffsetDateTime::toInstant).orElse(null);
    }

    private Instant registrataIl(UUID comunicazione, UUID destinatario) {
        return jdbc.queryForObject("""
                select registrato_il from comunicazioni_avvisi_operativi
                where comunicazione_id = ? and destinatario_id = ?
                """, OffsetDateTime.class, comunicazione, destinatario).toInstant();
    }

    private Map<String, Object> email(UUID comunicazione, UUID destinatario) {
        return jdbc.queryForMap("""
                select stato, aggiornato_il from comunicazioni_avvisi_email
                where comunicazione_id = ? and destinatario_id = ?
                """, comunicazione, destinatario);
    }

    private static Instant istante(Object valore) {
        return valore instanceof OffsetDateTime data ? data.toInstant() : ((java.sql.Timestamp) valore).toInstant();
    }
}
