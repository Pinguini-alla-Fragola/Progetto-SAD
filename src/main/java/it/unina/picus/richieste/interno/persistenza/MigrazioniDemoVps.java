package it.unina.picus.richieste.interno.persistenza;

import java.sql.DriverManager;
import java.sql.SQLException;

import org.flywaydb.core.Flyway;

/** Job di rilascio del VPS. Usa gli stessi script e preflight di PICUS senza avviare webapp o code. */
public final class MigrazioniDemoVps {
    private MigrazioniDemoVps() {}

    public static void main(String[] args) throws SQLException {
        String url = System.getenv("PICUS_DB_URL");
        String password = System.getenv("PICUS_DB_PASSWORD");
        String user = "picus_migrator";
        Flyway.configure().dataSource(url, user, password)
                .locations("classpath:db/migration", "classpath:db/postgresql")
                .callbacks(new PreflightMigrazioniRichieste()).load().migrate();

        // Assegna i permessi anche alle tabelle appena create. Lo storico Flyway resta del migratore.
        try (var connessione = DriverManager.getConnection(url, user, password);
                var sql = connessione.createStatement()) {
            connessione.setAutoCommit(false);
            sql.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO picus_runtime");
            sql.execute("REVOKE ALL ON TABLE public.flyway_schema_history FROM picus_runtime");
            sql.execute("GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO picus_runtime");
            connessione.commit();
        }
    }
}
