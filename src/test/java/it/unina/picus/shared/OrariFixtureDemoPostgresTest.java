package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.utility.MountableFile;

class OrariFixtureDemoPostgresTest {
    private static final String COORDINAMENTO = "demo-coordinamento.sql";
    private static final String CAMPANIA = "demo-opt-mappa.sql";
    private static final String MARCATORE = "simulazione-campania-offerte-orari-v2";
    private static final String CONTEGGIO = """
            select count(*) from catalogo_offerte_opt o
            join utenze_account a on a.id = o.opt_id
            join catalogo_misure m on m.id = o.misura_id
            where o.attiva and m.attiva and a.stato = 'ATTIVO'
              and (a.email = 'opt-b@picus.test' or a.email ~ '^opt-mappa-[0-9]{3}@example[.]invalid$')
            """;
    private static final String SENZA_FASCE = """
              and not exists (select 1 from catalogo_orari_settimanali f
                              where f.opt_id = o.opt_id and f.misura_id = o.misura_id)
            """;

    private PostgresqlCondiviso.Database database;
    private JdbcTemplate jdbc;

    @BeforeEach
    void preparaDatabaseDemo() throws Exception {
        database = PostgresqlCondiviso.databaseMigrato("orari_fixture_demo");
        jdbc = database.jdbc();
        jdbc.execute("create schema if not exists picus_demo");
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/demo/prepara.sql")));
        jdbc.execute("""
                insert into picus_demo.credenziali values (true, 'hash-di-prova');
                insert into utenze_account (id, email, password_hash, nome, ruolo, stato) values
                    (gen_random_uuid(), 'banco@picus.test', 'hash-di-prova', 'Banco', 'BANCO', 'ATTIVO'),
                    (gen_random_uuid(), 'opt-a@picus.test', 'hash-di-prova', 'OPT A', 'OPT', 'ATTIVO'),
                    (gen_random_uuid(), 'opt-b@picus.test', 'hash-di-prova', 'OPT B', 'OPT', 'ATTIVO'),
                    (gen_random_uuid(), 'operatore@picus.test', 'hash-di-prova', 'Operatore', 'OPERATORE', 'ATTIVO');
                insert into utenze_profili_opt (account_id, codice_struttura, comune_codice)
                select id, case when email = 'opt-a@picus.test' then 'OPT-01' else 'OPT-02' end, 'napoli'
                from utenze_account where ruolo = 'OPT';
                insert into utenze_profili_operatore (account_id, tipologia, comune_codice)
                select id, 'INTERNO_BANCO', 'napoli' from utenze_account where ruolo = 'OPERATORE';
                """);
    }

    @Test
    void ilSeedNuovoRegistraLeCoppieConGliIdECompletaAncheOptB() throws Exception {
        caricaFixture();

        assertThat(conta(CONTEGGIO)).isEqualTo(1013);
        assertThat(conta(CONTEGGIO + SENZA_FASCE)).isZero();
        assertThat(conta("select count(*) from picus_demo.offerte_fixture")).isEqualTo(1013);
        assertThat(conta("""
                select count(*) from picus_demo.offerte_fixture f join utenze_account a on a.id = f.opt_id
                where f.fixture = 'coordinamento-v1' and a.email = 'opt-b@picus.test' and f.misura_id = 1
                """)).isEqualTo(1);
    }

    @Test
    void dopoLaRegistrazioneContinuaAUsareLaMisuraOriginaleAncheSeIlCodiceVieneRiassegnato() throws Exception {
        caricaFixture();
        jdbc.execute("""
                update catalogo_misure set codice = 'ALT03' where id = 3;
                insert into catalogo_misure (codice, nome, descrizione) values ('M03', 'Misura di prova', 'Altra misura');
                insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
                select a.id, m.id, true, true from utenze_account a cross join catalogo_misure m
                where a.email = 'opt-mappa-002@example.invalid' and m.codice = 'M03';
                delete from catalogo_orari_settimanali f using utenze_account a
                where f.opt_id = a.id and a.email = 'opt-mappa-002@example.invalid' and f.misura_id = 3;
                """);

        caricaFixture();

        assertThat(conta(CONTEGGIO + SENZA_FASCE + " and m.id = 3")).isZero();
        assertThat(conta(CONTEGGIO + SENZA_FASCE + " and m.codice = 'M03'")).isEqualTo(1);
        assertThat(conta("select count(*) from picus_demo.offerte_fixture")).isEqualTo(1013);
    }

    @Test
    void aggiornaLeOfferteRinominateDelVolumePrecedenteSenzaSpostareFasceOModifiche() throws Exception {
        volumePrecedente();
        jdbc.execute("""
                update catalogo_misure set codice = 'ALT03' where id = 3;
                update catalogo_misure set codice = 'ALT01' where id = 1;
                insert into catalogo_orari_settimanali (opt_id, misura_id, giorno, inizio, fine)
                select id, 3, 5, time '14:45', time '17:15'
                from utenze_account where email = 'opt-mappa-002@example.invalid';
                update catalogo_offerte_opt set versione_orari = 7
                where misura_id = 3 and opt_id = (select id from utenze_account where email = 'opt-mappa-002@example.invalid');
                update catalogo_offerte_opt set attiva = false
                where misura_id = 3 and opt_id = (select id from utenze_account where email = 'opt-mappa-013@example.invalid');
                insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
                select id, 12, false, true from utenze_account where email = 'opt-mappa-002@example.invalid';
                """);

        caricaFixture();
        int totaleFasce = conta("select count(*) from catalogo_orari_settimanali");
        caricaFixture();

        assertThat(conta(CONTEGGIO)).isEqualTo(1013);
        assertThat(conta(CONTEGGIO + SENZA_FASCE)).as("solo l’offerta manuale").isEqualTo(1);
        assertThat(conta(CONTEGGIO + SENZA_FASCE + " and m.id in (1, 3)")).isZero();
        assertThat(conta("select count(*) from catalogo_orari_settimanali")).isEqualTo(totaleFasce);
        assertThat(conta("""
                select count(*) from picus_demo.fixture where nome = 'simulazione-campania-offerte-orari-v2'
                """)).isEqualTo(1);
        assertThat(conta("""
                select count(*) from catalogo_offerte_opt o join utenze_account a on a.id=o.opt_id
                join catalogo_orari_settimanali f using (opt_id, misura_id)
                where a.email='opt-mappa-002@example.invalid' and o.misura_id=3 and o.versione_orari=7
                  and f.giorno=5 and f.inizio=time '14:45' and f.fine=time '17:15'
                """)).isEqualTo(1);
        assertThat(conta("""
                select count(*) from catalogo_orari_settimanali f join utenze_account a on a.id=f.opt_id
                where a.email='opt-mappa-013@example.invalid' and f.misura_id=3
                """)).isZero();
    }

    @Test
    void ilCodiceRiassegnatoBloccaLImportSenzaAttestarlo() throws Exception {
        volumePrecedente();
        jdbc.execute("""
                update catalogo_misure set codice = 'ALT03' where id = 3;
                insert into catalogo_misure (codice, nome, descrizione) values ('M03', 'Misura di prova', 'Altra misura');
                """);

        for (int tentativo = 0; tentativo < 2; tentativo++) {
            ExecResult esito = esegui(CAMPANIA);
            assertThat(esito.getExitCode()).isNotZero();
            assertThat(esito.getStderr()).contains("Origine delle offerte Campania non verificabile");
        }

        assertThat(conta("select count(*) from picus_demo.fixture where nome = '" + MARCATORE + "'")).isZero();
        assertThat(conta("select count(*) from picus_demo.offerte_fixture")).isZero();
        assertThat(conta("select count(*) from catalogo_orari_settimanali")).isZero();
    }

    private void volumePrecedente() throws Exception {
        caricaFixture();
        // Riproduce un volume con le vecchie coppie senza provenienza, anche se aveva il marcatore precedente.
        jdbc.execute("""
                delete from picus_demo.offerte_fixture;
                delete from catalogo_orari_settimanali;
                update catalogo_offerte_opt set versione_orari = 0;
                delete from picus_demo.fixture where nome in (
                    'coordinamento-offerta-orari-v1', 'simulazione-campania-offerte-orari-v2'
                );
                insert into picus_demo.fixture (nome) values ('simulazione-campania-offerte-orari-v1');
                """);
    }

    private void caricaFixture() throws Exception {
        for (String file : new String[]{COORDINAMENTO, CAMPANIA}) {
            ExecResult esito = esegui(file);
            assertThat(esito.getExitCode()).as("%s: %s", file, esito.getStderr()).isZero();
        }
    }

    private ExecResult esegui(String file) throws Exception {
        var postgres = PostgresqlCondiviso.container();
        String destinazione = "/tmp/" + database.nome() + "-" + file;
        postgres.copyFileToContainer(MountableFile.forHostPath(Path.of("scripts/db", file)), destinazione);
        return postgres.execInContainer("psql", "-X", "-U", database.utente(), "-d", database.nome(),
                "-v", "ON_ERROR_STOP=1", "-f", destinazione);
    }

    private int conta(String query) {
        return jdbc.queryForObject(query, Integer.class);
    }
}
