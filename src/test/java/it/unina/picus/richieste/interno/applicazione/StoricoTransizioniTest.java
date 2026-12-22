package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * STATE-005 (Q-21): ogni cambio di stato della pratica lascia una riga nello storico, con autore,
 * ruolo e istante, nella stessa transazione del cambio. Il dettaglio legge da lì l'istante dell'esito.
 */
@DisplayName("STATE-005 · Storico dei cambi di stato delle pratiche")
class StoricoTransizioniTest extends BlackBoxPostgresTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("dall'invio all'annullamento ogni cambio registra stati, autore e ruolo, in ordine")
    void percorsoCompleto() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaConfermata(titolare, erogatore);
        scenario.annullamento().annullaRichiesta(titolare.identita(), id, "Motivo sintetico");

        UUID banco = scenario.banco().id();
        assertThat(storico(id)).containsExactly(
                new Riga(null, "CREATA", titolare.id(), "OPT"),
                new Riga("CREATA", "PRESA_IN_CARICO", banco, "BANCO"),
                new Riga("PRESA_IN_CARICO", "IN_PROGRAMMAZIONE", banco, "BANCO"),
                new Riga("IN_PROGRAMMAZIONE", "CONFERMATA", banco, "BANCO"),
                new Riga("CONFERMATA", "ANNULLATA", titolare.id(), "OPT"));
        assertThat(scenario.istantanea(id).esitoIl())
                .as("il dettaglio riporta l'istante dell'annullamento").isEqualTo(ultimoIstante(id));
    }

    @Test
    @DisplayName("il rifiuto del Banco è l'esito della pratica e ne riporta l'istante")
    void rifiuto() {
        UUID id = scenario.richiestaRifiutata(scenario.optRichiedente());

        assertThat(storico(id).getLast())
                .isEqualTo(new Riga("PRESA_IN_CARICO", "RIFIUTATA", scenario.banco().id(), "BANCO"));
        assertThat(scenario.istantanea(id).esitoIl()).isEqualTo(ultimoIstante(id));
    }

    @Test
    @DisplayName("la conferma restituisce subito l'istante registrato nello storico")
    void conferma() {
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaInProgrammazione(titolare, scenario.erogatore(TipoErogatore.OPT));

        var confermata = scenario.coordinamento().confermaAccordo(scenario.banco().identita(), id,
                ScenarioAccessi.ACCORDO);

        assertThat(confermata.esitoIl()).isEqualTo(ultimoIstante(id));
        assertThat(scenario.istantanea(id).esitoIl()).isEqualTo(confermata.esitoIl());
    }

    @Test
    @DisplayName("l'annullamento dopo la revoca dell'erogatore non ha autore")
    void annullamentoPerRevoca() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);

        scenario.amministrazione().revocaUtenzaOpt(scenario.banco().identita(), erogatore.id());

        assertThat(scenario.istantanea(id).richiesta().stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(storico(id).getLast()).isEqualTo(new Riga("IN_PROGRAMMAZIONE", "ANNULLATA", null, null));
    }

    @Test
    @DisplayName("una transizione rifiutata non lascia righe nello storico")
    void transizioneRifiutata() {
        UUID id = scenario.richiestaPresaInCarico(scenario.optRichiedente());
        int prima = storico(id).size();

        assertThatThrownBy(() -> scenario.coordinamento().prendiInCarico(scenario.banco().identita(), id))
                .isInstanceOf(ConflittoRichiestaException.class);

        assertThat(storico(id)).hasSize(prima);
    }

    @Test
    @DisplayName("una pratica ancora aperta non ha un esito")
    void praticaAperta() {
        UUID id = scenario.richiestaPresaInCarico(scenario.optRichiedente());

        assertThat(storico(id)).hasSize(2);
        assertThat(scenario.istantanea(id).esitoIl()).isNull();
    }

    @Test
    @DisplayName("una pratica chiusa prima dello storico resta senza esito")
    void esitoPrecedenteAlloStorico() {
        UUID id = scenario.richiestaRifiutata(scenario.optRichiedente());
        // Come le pratiche chiuse prima della V36: nessuna transizione e nessun istante sulla riga (V63).
        jdbc.update("delete from richieste_transizioni where richiesta_id = ? and stato_a = 'RIFIUTATA'", id);
        jdbc.update("update richieste set esito_il = null where id = ?", id);

        assertThat(scenario.istantanea(id).esitoIl()).isNull();
    }

    @Test
    @DisplayName("il database rifiuta un passaggio che il ciclo di vita non prevede")
    void passaggioNonPrevisto() {
        UUID id = scenario.richiestaRifiutata(scenario.optRichiedente());

        assertThatThrownBy(() -> jdbc.update("""
                insert into richieste_transizioni (id, richiesta_id, stato_da, stato_a, avvenuta_il)
                values (gen_random_uuid(), ?, 'CREATA', 'CONFERMATA', now())
                """, id)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_richieste_transizioni_arco");
    }

    private List<Riga> storico(UUID richiestaId) {
        return jdbc.query("""
                select stato_da, stato_a, attore_id, ruolo_attore from richieste_transizioni
                where richiesta_id = ? order by avvenuta_il, id
                """, (rs, n) -> new Riga(rs.getString("stato_da"), rs.getString("stato_a"),
                        rs.getObject("attore_id", UUID.class), rs.getString("ruolo_attore")), richiestaId);
    }

    private Instant ultimoIstante(UUID richiestaId) {
        return jdbc.queryForObject("select max(avvenuta_il) from richieste_transizioni where richiesta_id = ?",
                Timestamp.class, richiestaId).toInstant();
    }

    private record Riga(String statoDa, String statoA, UUID attoreId, String ruolo) {}
}
