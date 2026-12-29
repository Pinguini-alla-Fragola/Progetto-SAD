package it.unina.picus.utenze.interno.persistenza;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
class UtenzeDemo implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final String password;
    private final boolean preparaSchema;
    private final PasswordEncoder encoder;
    private final TokenRecuperoPasswordRepository recuperi;
    private final AccountRepository accounts;
    private final Clock clock;

    UtenzeDemo(JdbcTemplate jdbc, PasswordEncoder encoder, TokenRecuperoPasswordRepository recuperi,
            AccountRepository accounts,
            @Value("${PICUS_DEMO_PASSWORD}") String password,
            @Value("${PICUS_DEMO_PREPARA_SCHEMA:true}") boolean preparaSchema, Clock clock) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.recuperi = recuperi;
        this.accounts = accounts;
        this.clock = clock;
        this.password = password;
        this.preparaSchema = preparaSchema;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // La fixture della simulazione usa lo stesso lock mentre copia gli hash degli account di prova.
        jdbc.execute("select pg_advisory_xact_lock(250, 230000)");
        if (preparaSchema) {
            jdbc.execute("create schema if not exists picus_demo");
            jdbc.execute((ConnectionCallback<Void>) connessione -> {
                new ResourceDatabasePopulator(new ClassPathResource("db/demo/prepara.sql")).populate(connessione);
                return null;
            });
        }

        String precedente = jdbc.query("select password_hash from picus_demo.credenziali",
                rs -> rs.next() ? rs.getString(1) : null);
        boolean cambiata = precedente == null || !encoder.matches(password, precedente);
        String hash = cambiata ? encoder.encode(password) : precedente;

        creaAccount("banco@picus.test", "Banco Demo", "BANCO", hash);
        creaOpt("opt-a@picus.test", "OPT A", "OPT-01", "napoli", hash);
        creaOpt("opt-b@picus.test", "OPT B", "OPT-02", "pozzuoli", hash);

        String operatore = "operatore@picus.test";
        creaAccount(operatore, "Operatore Demo", "OPERATORE", hash);
        // Con il codice fiscale l'operatore della demo può inviare la scheda trimestrale; un codice già registrato resta.
        jdbc.update("""
                insert into utenze_profili_operatore (account_id, tipologia, comune_codice, codice_fiscale, nome, cognome)
                select id, 'INTERNO_BANCO', 'napoli', 'DMOPTR80A01F839O', 'Operatore', 'Demo'
                from utenze_account where email = ? and ruolo = 'OPERATORE'
                on conflict (account_id) do update set codice_fiscale = coalesce(
                    utenze_profili_operatore.codice_fiscale, excluded.codice_fiscale),
                    nome = coalesce(utenze_profili_operatore.nome, excluded.nome),
                    cognome = coalesce(utenze_profili_operatore.cognome, excluded.cognome)
                """, operatore);
        if (cambiata) {
            allineaPassword(hash);
        }
    }

    private void creaOpt(String email, String nome, String codiceStruttura, String comune, String hash) {
        creaAccount(email, nome, "OPT", hash);
        jdbc.update("""
                insert into utenze_profili_opt (account_id, codice_struttura, comune_codice)
                select id, ?, ?
                from utenze_account where email = ? and ruolo = 'OPT'
                on conflict (account_id) do nothing
                """, codiceStruttura, comune, email);
    }

    private void creaAccount(String email, String nome, String ruolo, String hash) {
        jdbc.update("""
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
                values (?, ?, ?, ?, ?, 'ATTIVO')
                on conflict ((lower(email))) do nothing
                """, UUID.randomUUID(), email, hash, nome, ruolo);
        jdbc.update("""
                insert into picus_demo.account_di_prova (account_id)
                select id from utenze_account where email = ? and ruolo = ?
                on conflict do nothing
                """, email, ruolo);
    }

    private void allineaPassword(String nuovoHash) {
        var accountDemo = jdbc.query("""
                select a.id, a.password_hash from picus_demo.account_di_prova d
                join utenze_account a on a.id = d.account_id
                where a.password_hash is not null or a.stato = 'ATTIVO'
                order by a.id for update of a
                """, (rs, i) -> new Credenziali(rs.getObject("id", UUID.class), rs.getString("password_hash")));
        Instant ora = Instant.now(clock);
        for (Credenziali account : accountDemo) {
            if (account.hash() == null || (!nuovoHash.equals(account.hash()) && !encoder.matches(password, account.hash()))) {
                accounts.aggiornaHash(account.id(), nuovoHash);
                recuperi.invalidaTokenAttiviPerAccount(account.id(), ora);
            }
        }
        jdbc.update("""
                insert into picus_demo.credenziali (singleton, password_hash) values (true, ?)
                on conflict (singleton) do update set password_hash = excluded.password_hash
                """, nuovoHash);
    }

    private record Credenziali(UUID id, String hash) {}
}
