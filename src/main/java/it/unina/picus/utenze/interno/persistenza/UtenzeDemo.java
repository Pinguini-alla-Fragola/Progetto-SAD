package it.unina.picus.utenze.interno.persistenza;

import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
class UtenzeDemo implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final String password;
    private final PasswordEncoder encoder;
    private final TokenRecuperoPasswordRepository recuperi;

    UtenzeDemo(JdbcTemplate jdbc, PasswordEncoder encoder, TokenRecuperoPasswordRepository recuperi,
            @Value("${PICUS_DEMO_PASSWORD}") String password) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.recuperi = recuperi;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // La fixture della simulazione usa lo stesso lock mentre copia gli hash degli account di prova.
        jdbc.execute("select pg_advisory_xact_lock(250, 230000)");
        allineaPassword();
        creaAccount("banco@picus.test", "Banco Demo", "BANCO");
        creaOpt("opt-a@picus.test", "OPT A", "OPT-01", "napoli", "00000000001");
        creaOpt("opt-b@picus.test", "OPT B", "OPT-02", "pozzuoli", "00000000002");

        String operatore = "operatore@picus.test";
        creaAccount(operatore, "Operatore Demo", "OPERATORE");
        jdbc.update("""
                insert into utenze_profili_operatore (account_id, tipologia, comune_codice)
                select id, 'INTERNO_BANCO', 'napoli'
                from utenze_account where email = ? and ruolo = 'OPERATORE'
                on conflict (account_id) do nothing
                """, operatore);
    }

    private void creaOpt(String email, String nome, String codiceStruttura, String comune, String codiceFiscale) {
        creaAccount(email, nome, "OPT");
        jdbc.update("""
                insert into utenze_profili_opt (account_id, codice_struttura, comune_codice, codice_fiscale)
                select id, ?, ?, ?
                from utenze_account where email = ? and ruolo = 'OPT'
                on conflict (account_id) do nothing
                """, codiceStruttura, comune, codiceFiscale, email);
    }

    private void creaAccount(String email, String nome, String ruolo) {
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from utenze_account where lower(email) = ?)", Boolean.class, email))) {
            return;
        }
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, 'ATTIVO')
                on conflict ((lower(email))) do nothing
                """, UUID.randomUUID(), email, encoder.encode(password), nome, ruolo);
    }

    private void allineaPassword() {
        jdbc.execute("create schema if not exists picus_demo");
        jdbc.execute("""
                create table if not exists picus_demo.credenziali (
                    singleton boolean primary key check (singleton),
                    password_hash text not null
                )
                """);
        String ultimaConfigurata = jdbc.query("select password_hash from picus_demo.credenziali",
                rs -> rs.next() ? rs.getString(1) : null);
        if (ultimaConfigurata != null && encoder.matches(password, ultimaConfigurata)) {
            return;
        }

        boolean simulazioneCaricata = Boolean.TRUE.equals(jdbc.queryForObject(
                "select to_regclass('picus_demo.fixture') is not null", Boolean.class))
                && Boolean.TRUE.equals(jdbc.queryForObject("""
                        select exists (select 1 from picus_demo.fixture where nome = 'simulazione-campania-v1')
                        """, Boolean.class));
        var accountDemo = jdbc.query("""
                select id, password_hash from utenze_account
                where (password_hash is not null or stato = 'ATTIVO') and (
                    (email = 'banco@picus.test' and ruolo = 'BANCO')
                    or (email in ('opt-a@picus.test', 'opt-b@picus.test') and ruolo = 'OPT')
                    or (email = 'operatore@picus.test' and ruolo = 'OPERATORE')
                    or (? and (
                        (email ~ '^opt-mappa-00[1-3]@example[.]invalid$' and ruolo = 'OPT')
                        or (email ~ '^operatore-demo-0[1-3]@example[.]invalid$' and ruolo = 'OPERATORE')
                    ))
                )
                order by id for update
                """, (rs, i) -> new Credenziali(rs.getObject("id", UUID.class), rs.getString("password_hash")),
                simulazioneCaricata);
        Instant ora = Instant.now();
        for (Credenziali account : accountDemo) {
            if (account.hash() == null || !encoder.matches(password, account.hash())) {
                jdbc.update("""
                        update utenze_account set password_hash = ?, versione_credenziali = versione_credenziali + 1
                        where id = ?
                        """, encoder.encode(password), account.id());
                recuperi.invalidaTokenAttiviPerAccount(account.id(), ora);
            }
        }
        jdbc.update("""
                insert into picus_demo.credenziali (singleton, password_hash) values (true, ?)
                on conflict (singleton) do update set password_hash = excluded.password_hash
                """, encoder.encode(password));
    }

    private record Credenziali(UUID id, String hash) {}
}
