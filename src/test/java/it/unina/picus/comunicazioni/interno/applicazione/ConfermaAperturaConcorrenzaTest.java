package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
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

import it.unina.picus.comunicazioni.interno.dominio.ArchivioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.OrigineConferma;
import it.unina.picus.comunicazioni.interno.dominio.RiscontroLettura;
import it.unina.picus.shared.AttesaLock;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Conferma all'apertura e cambio della scelta del Banco in due transazioni distinte su PostgreSQL. La conferma legge
 * la scelta con un lock condiviso fino al commit: in entrambi gli ordini il riscontro segue la scelta in vigore quando
 * viene registrato, e due conferme all'apertura insieme non si aspettano. {@code pg_blocking_pids} assicura che la
 * seconda transazione aspetti davvero la prima.
 */
@IntegrazionePostgresql
@DisplayName("Conferma all'apertura e cambio della scelta del Banco in transazioni concorrenti su PostgreSQL")
class ConfermaAperturaConcorrenzaTest {

    private static final Instant CAMBIO = Instant.parse("2026-11-22T09:00:00Z");

    @Autowired
    private ServizioConfermaRicezione servizio;

    @Autowired
    private ArchivioImpostazioneLettura impostazione;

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
    @DisplayName("Conferma all'apertura in corso: il cambio al pulsante aspetta il commit, la conferma resta com'è")
    void confermaPrimaDelCambio() throws Exception {
        UUID id = comunicazione();

        var esito = secondaInAttesa(
                () -> servizio.confermaRicezione(opt(optA), id, OrigineConferma.APERTURA),
                () -> new TransactionTemplate(transazioni).execute(stato -> scegliIlPulsante()));

        assertThat(esito.prima().allApertura()).isTrue();
        assertThat(esito.seconda()).as("il cambio riesce dopo la conferma").isTrue();
        assertThat(allApertura()).isFalse();
        assertThat(riscontro(id, optA)).isEqualTo(esito.prima());
    }

    @Test
    @DisplayName("Cambio al pulsante in corso: la conferma all'apertura aspetta, vede il pulsante e non registra nulla")
    void cambioPrimaDellaConferma() throws Exception {
        UUID id = comunicazione();

        var esito = secondaInAttesa(
                this::scegliIlPulsante,
                () -> rifiuto(() -> servizio.confermaRicezione(opt(optA), id, OrigineConferma.APERTURA)));

        assertThat(esito.prima()).isTrue();
        assertThat(esito.seconda()).isInstanceOf(ConfermaConPulsanteException.class);
        assertThat(riscontro(id, optA)).isEqualTo(RiscontroLettura.NESSUNO);
    }

    @Test
    @DisplayName("Due conferme all'apertura insieme non si aspettano: il lock sulla scelta del Banco è condiviso")
    void confermeInsiemeNonSiAspettano() throws Exception {
        UUID id = comunicazione();
        CountDownLatch primaEseguita = new CountDownLatch(1);
        CountDownLatch rilascia = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<RiscontroLettura> prima = pool.submit(() -> new TransactionTemplate(transazioni).execute(stato -> {
                RiscontroLettura riscontro = servizio.confermaRicezione(opt(optA), id, OrigineConferma.APERTURA);
                primaEseguita.countDown();
                attendi(rilascia);
                return riscontro;
            }));
            assertThat(primaEseguita.await(10, TimeUnit.SECONDS)).as("la prima conferma deve partire").isTrue();
            Future<RiscontroLettura> seconda = pool.submit(
                    () -> servizio.confermaRicezione(opt(optB), id, OrigineConferma.APERTURA));
            try {
                assertThat(seconda.get(5, TimeUnit.SECONDS).allApertura()).isTrue();
            } catch (TimeoutException ex) {
                throw new AssertionError("La seconda conferma non doveva aspettare la prima", ex);
            } finally {
                rilascia.countDown();
            }
            assertThat(prima.get(15, TimeUnit.SECONDS).allApertura()).isTrue();
        } finally {
            rilascia.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(15, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        }
    }

    // ------------------------------------------------------------------ supporto

    private record Esito<P, S>(P prima, S seconda) {}

    /**
     * Esegue la prima operazione in una transazione che resta aperta finché la seconda non risulta in attesa dei suoi
     * lock; poi fa commit e aspetta che anche la seconda finisca. La seconda apre da sé le transazioni che le servono.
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
            Future<S> futuraSeconda = pool.submit(seconda);
            try {
                AttesaLock.attendiInCoda(jdbc, pidPrima.get(), 1, "transazioni dietro al lock della prima");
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

    /** Il Banco passa al pulsante partendo dalla revisione attuale, come fa la pagina delle impostazioni. */
    private boolean scegliIlPulsante() {
        long versione = impostazione.leggi().versioneRecord();
        return impostazione.aggiorna(false, versione, banco, CAMBIO);
    }

    private static RuntimeException rifiuto(Runnable comando) {
        try {
            comando.run();
            return null;
        } catch (RuntimeException ex) {
            return ex;
        }
    }

    private static IdentitaAutenticata opt(UUID account) {
        return new IdentitaAutenticata(account, RuoloUtente.OPT);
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

    /** Comunicazione del Banco alle due OPT, con la conferma all'apertura in vigore. */
    private UUID comunicazione() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, inviata_il, genere)
                values (?, ?, 'Ritiro di dicembre', 'Testo sintetico', 'GRUPPO_OPT', ?, 'COMUNICAZIONE')
                """, id, banco, Timestamp.from(Instant.parse("2026-11-22T08:00:00Z")));
        for (UUID destinatario : new UUID[] {optA, optB}) {
            jdbc.update("insert into comunicazioni_destinatari (comunicazione_id, destinatario_id) values (?, ?)",
                    id, destinatario);
        }
        assertThat(allApertura()).as("la conferma all'apertura è la scelta iniziale").isTrue();
        return id;
    }

    private boolean allApertura() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select conferma_all_apertura from comunicazioni_impostazione_lettura", Boolean.class));
    }

    private RiscontroLettura riscontro(UUID comunicazione, UUID destinatario) {
        return jdbc.queryForObject("""
                select confermata_il, confermata_all_apertura from comunicazioni_destinatari
                where comunicazione_id = ? and destinatario_id = ?
                """, (rs, riga) -> {
            OffsetDateTime confermata = rs.getObject("confermata_il", OffsetDateTime.class);
            return new RiscontroLettura(confermata == null ? null : confermata.toInstant(),
                    rs.getBoolean("confermata_all_apertura"));
        }, comunicazione, destinatario);
    }
}
