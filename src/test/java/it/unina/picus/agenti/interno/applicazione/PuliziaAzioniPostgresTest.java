package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

@IntegrazionePostgresql
@DisplayName("Assistenti AI: pulizia di azioni, collegamenti chiusi e tentativi decisi")
class PuliziaAzioniPostgresTest {

    @Autowired
    private PuliziaAzioni pulizia;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID account;

    @BeforeEach
    void prepara() {
        DatiSintetici dati = new DatiSintetici(jdbc);
        dati.svuota();
        account = dati.opt("OPT di prova", "napoli");
    }

    @Test
    @DisplayName("Spariscono solo le righe chiuse da oltre 30 giorni; aperte, recenti e in sospeso restano")
    void soloLeRigheVecchie() {
        collegamento("revocato-vecchio", 1, 31);
        collegamento("scaduto-vecchio", -31, null);
        collegamento("revocato-recente", -31, 29);
        collegamento("scaduto-recente", -29, null);
        collegamento("aperto", 1, null);
        UUID recente = azione("revocato-recente", 29);
        azione("aperto", 31);
        tentativo("deciso-vecchio.example", 31);
        tentativo("deciso-recente.example", 29);
        tentativo("in-sospeso.example", null);

        pulizia.elimina();

        assertThat(jdbc.queryForList("select id from agenti_collegamenti order by id", String.class))
                .containsExactly("aperto", "revocato-recente", "scaduto-recente");
        assertThat(jdbc.queryForList("select id from agenti_azioni", UUID.class)).containsExactly(recente);
        assertThat(jdbc.queryForList("select host from agenti_tentativi order by host", String.class))
                .containsExactly("deciso-recente.example", "in-sospeso.example");
    }

    /** Collegamento il cui rinnovo scade tra {@code scadeTra} giorni, revocato {@code revocatoDa} giorni fa. */
    private void collegamento(String id, int scadeTra, Integer revocatoDa) {
        jdbc.update("""
                insert into agenti_collegamenti (id, account_id, ruolo, versione_credenziali, client_id, client_nome,
                    ambiti, creato_il, refresh_scade_il, revocato_il)
                values (?, ?, 'OPT', 0, ?, 'Assistente di prova', 'picus.lettura', ?, ?, ?)
                """, id, account, "https://" + id + ".example/client.json", giorniFa(90), giorniFa(-scadeTra),
                revocatoDa == null ? null : giorniFa(revocatoDa));
    }

    private UUID azione(String collegamento, int creataDa) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into agenti_azioni (id, account_id, ruolo, collegamento_id, tipo, parametri, creata_il, scade_il,
                    stato)
                values (?, ?, 'OPT', ?, 'CONFERMA_LETTURA', '{}', ?, ?, 'IN_ATTESA')
                """, id, account, collegamento, giorniFa(creataDa), giorniFa(creataDa - 1));
        return id;
    }

    private void tentativo(String host, Integer decisoDa) {
        jdbc.update("""
                insert into agenti_tentativi (id, host, account_id, ruolo, tentato_il, deciso_il)
                values (?, ?, ?, 'OPT', ?, ?)
                """, UUID.randomUUID(), host, account, giorniFa(60), decisoDa == null ? null : giorniFa(decisoDa));
    }

    private static Timestamp giorniFa(int giorni) {
        return Timestamp.from(Instant.now().minus(giorni, ChronoUnit.DAYS));
    }
}
