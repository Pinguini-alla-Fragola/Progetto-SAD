package it.unina.picus.rendicontazione.comune;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Attese dei test di concorrenza su PostgreSQL: il test tiene un lock in una transazione aperta e procede solo quando
 * vede davvero le altre sessioni ferme dietro di lui ({@code pg_blocking_pids}). Se l'attesa non si verifica entro
 * {@link #TIMEOUT} il test fallisce: con comandi di fatto seriali le asserzioni successive passerebbero senza aver
 * provato il lock.
 *
 * <p>Ogni lettura azzera prima lo snapshot delle statistiche: dentro una transazione PostgreSQL conserva
 * {@code pg_stat_activity} letto la prima volta, mentre {@code pg_blocking_pids} vede i blocchi attuali.</p>
 */
public final class AttesaLock {

    /** Tempo massimo di ogni attesa; un'attesa riuscita finisce appena la condizione è vera. */
    public static final Duration TIMEOUT = Duration.ofSeconds(30);

    private static final long PASSO_MILLIS = 20;

    /** Sessioni bloccate dal processo indicato, direttamente o attraverso altre sessioni in coda. */
    private static final String SESSIONI_IN_CODA = """
            with recursive in_coda(pid) as (
                select a.pid from pg_stat_activity a where ? = any(pg_blocking_pids(a.pid))
                union
                select a.pid from pg_stat_activity a join in_coda c on c.pid = any(pg_blocking_pids(a.pid))
            )
            select count(*) from in_coda
            """;

    private AttesaLock() {
    }

    /**
     * Attende che almeno {@code attese} sessioni siano in coda dietro al processo {@code processo}. La prima aspetta
     * direttamente il processo che tiene il lock, le successive possono accodarsi dietro la prima: per questo la
     * catena delle attese si segue in modo ricorsivo. Un'attesa estranea nello stesso database non conta.
     *
     * @param cosa che cosa è atteso in coda, per il messaggio d'errore (per esempio «comandi sul lock della richiesta»)
     */
    public static void attendiInCoda(JdbcTemplate jdbc, int processo, int attese, String cosa)
            throws InterruptedException {
        long limite = System.nanoTime() + TIMEOUT.toNanos();
        int inCoda;
        while ((inCoda = conta(jdbc, SESSIONI_IN_CODA, processo)) < attese) {
            if (System.nanoTime() >= limite) {
                throw new AssertionError("Dopo " + TIMEOUT.toSeconds() + " s solo " + inCoda + " su " + attese + " "
                        + cosa + " risultano in coda dietro al processo " + processo + ": la contesa non è avvenuta");
            }
            Thread.sleep(PASSO_MILLIS);
        }
    }

    /**
     * Attende che una sessione bloccata direttamente dal processo indicato sia ferma su un'istruzione che soddisfa
     * {@code istruzione}; il testo dell'istruzione arriva in minuscolo.
     *
     * @param descrizione l'istruzione attesa, per il messaggio d'errore
     */
    public static void attendiIstruzioneInCoda(JdbcTemplate jdbc, int processo, String descrizione,
            Predicate<String> istruzione) throws InterruptedException {
        long limite = System.nanoTime() + TIMEOUT.toNanos();
        List<String> inCoda;
        while ((inCoda = istruzioniBloccateDa(jdbc, processo)).stream()
                .map(query -> query.toLowerCase(Locale.ROOT)).noneMatch(istruzione)) {
            if (System.nanoTime() >= limite) {
                throw new AssertionError("Dopo " + TIMEOUT.toSeconds() + " s nessuna sessione è in coda ("
                        + descrizione + ") dietro al processo " + processo + "; istruzioni in coda: " + inCoda);
            }
            Thread.sleep(PASSO_MILLIS);
        }
    }

    /**
     * Attende che almeno una sessione del database sia ferma in attesa di un advisory lock. Il container è condiviso
     * da tutti i contesti del processo: un'attesa in un altro database non conta.
     */
    public static void attendiAdvisoryLock(JdbcTemplate jdbc) throws InterruptedException {
        long limite = System.nanoTime() + TIMEOUT.toNanos();
        while (conta(jdbc, "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                + " and wait_event = 'advisory' and datname = current_database()") < 1) {
            if (System.nanoTime() >= limite) {
                throw new AssertionError("Dopo " + TIMEOUT.toSeconds()
                        + " s nessuna sessione è in attesa di un advisory lock");
            }
            Thread.sleep(PASSO_MILLIS);
        }
    }

    /** Le istruzioni delle sessioni ferme in questo momento su un lock tenuto dal processo indicato. */
    public static List<String> istruzioniBloccateDa(JdbcTemplate jdbc, int processo) {
        jdbc.execute("select pg_stat_clear_snapshot()");
        return jdbc.queryForList("select query from pg_stat_activity where ? = any(pg_blocking_pids(pid))",
                String.class, processo);
    }

    private static int conta(JdbcTemplate jdbc, String conteggio, Object... argomenti) {
        jdbc.execute("select pg_stat_clear_snapshot()");
        Integer righe = jdbc.queryForObject(conteggio, Integer.class, argomenti);
        return righe == null ? 0 : righe;
    }
}
