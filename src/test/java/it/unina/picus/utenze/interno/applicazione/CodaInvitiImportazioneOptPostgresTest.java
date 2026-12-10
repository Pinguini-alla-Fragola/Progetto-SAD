package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Coda degli inviti delle OPT importate: una riga scartata non ferma il giro e l'ultimo tentativo automatico non
 * lascia righe morte. Il controllo periodico è spostato a un'ora, così solo il test prenota le righe.
 */
@IntegrazionePostgresql
@TestPropertySource(properties = "picus.utenze.importazione.intervallo-consegna-inviti=PT1H")
@DisplayName("Coda degli inviti delle OPT importate su PostgreSQL")
class CodaInvitiImportazioneOptPostgresTest {

    @Autowired
    private CodaInvitiImportazioneOpt coda;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transazioni;

    private DatiSintetici dati;

    @BeforeEach
    void prepara() {
        svuotaDati();
        dati = new DatiSintetici(jdbc);
    }

    @AfterEach
    void svuotaDati() {
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> {
            jdbc.update("delete from utenze_inviti_importazione_opt");
            new DatiSintetici(jdbc).svuota();
        });
    }

    @Test
    @DisplayName("Un account non più in attesa in testa alla coda è tolto e lo stesso giro prenota il successivo")
    void rigaScartataNonFermaIlGiro() {
        UUID attivata = optInAttesa("OPT già attivata");
        UUID inAttesa = optInAttesa("OPT in attesa");
        dati.impostaStatoAccount(attivata, "ATTIVO");
        accoda(attivata, 0, Instant.now().minus(2, ChronoUnit.MINUTES));
        accoda(inAttesa, 0, Instant.now().minus(1, ChronoUnit.MINUTES));

        var prenotazione = coda.prenota();

        assertThat(prenotazione).hasValueSatisfying(consegna -> {
            assertThat(consegna.accountId()).isEqualTo(inAttesa);
            assertThat(consegna.tentativo()).isEqualTo(1);
        });
        assertThat(tentativi(attivata)).isNull();
        assertThat(tentativi(inAttesa)).isEqualTo(1);
    }

    @Test
    @DisplayName("L'ultimo tentativo automatico toglie la riga: il Banco reinvia con un nuovo link")
    void ultimoTentativoSenzaRigaMorta() {
        UUID opt = optInAttesa("OPT difficile da raggiungere");
        accoda(opt, CodaInvitiImportazioneOpt.MASSIMO_TENTATIVI - 1, Instant.now().minus(1, ChronoUnit.MINUTES));

        var prenotazione = coda.prenota();

        assertThat(prenotazione).hasValueSatisfying(consegna ->
                assertThat(consegna.tentativo()).isEqualTo(CodaInvitiImportazioneOpt.MASSIMO_TENTATIVI));
        assertThat(tentativi(opt)).isNull();
        assertThat(coda.prenota()).isEmpty();
    }

    @Test
    @DisplayName("Solo righe di account non più in attesa: tutte tolte e coda vuota")
    void soloRigheScartate() {
        UUID revocata = optInAttesa("OPT revocata");
        UUID attivata = optInAttesa("OPT attivata");
        dati.impostaStatoAccount(revocata, "REVOCATO");
        dati.impostaStatoAccount(attivata, "ATTIVO");
        accoda(revocata, 0, Instant.now().minus(2, ChronoUnit.MINUTES));
        accoda(attivata, 2, Instant.now().minus(1, ChronoUnit.MINUTES));

        assertThat(coda.prenota()).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from utenze_inviti_importazione_opt", Integer.class))
                .isZero();
    }

    private UUID optInAttesa(String nome) {
        UUID id = dati.opt(nome, "napoli");
        dati.impostaStatoAccount(id, "IN_ATTESA_DI_ATTIVAZIONE");
        return id;
    }

    private void accoda(UUID accountId, int tentativi, Instant disponibileDal) {
        jdbc.update("insert into utenze_inviti_importazione_opt (account_id, tentativi, disponibile_dal) values (?, ?, ?)",
                accountId, tentativi, Timestamp.from(disponibileDal));
    }

    private Integer tentativi(UUID accountId) {
        return jdbc.query("select tentativi from utenze_inviti_importazione_opt where account_id = ?",
                rs -> rs.next() ? rs.getInt(1) : null, accountId);
    }
}
