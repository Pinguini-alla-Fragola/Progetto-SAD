package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
        assertEquals(ultimoIstante(id), scenario.istantanea(id).esitoIl(),
                "il dettaglio riporta l'istante dell'annullamento");
    }

    @Test
    @DisplayName("il rifiuto del Banco è l'esito della pratica e ne riporta l'istante")
    void rifiuto() {
        UUID id = scenario.richiestaRifiutata(scenario.optRichiedente());

        assertEquals(new Riga("PRESA_IN_CARICO", "RIFIUTATA", scenario.banco().id(), "BANCO"),
                storico(id).getLast());
        assertEquals(ultimoIstante(id), scenario.istantanea(id).esitoIl());
    }

    @Test
    @DisplayName("la conferma restituisce subito l'istante registrato nello storico")
    void conferma() {
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaInProgrammazione(titolare, scenario.erogatore(TipoErogatore.OPT));

        var confermata = scenario.coordinamento().confermaAccordo(scenario.banco().identita(), id,
                ScenarioAccessi.ACCORDO);

        assertEquals(ultimoIstante(id), confermata.esitoIl());
        assertEquals(confermata.esitoIl(), scenario.istantanea(id).esitoIl());
    }

    @Test
    @DisplayName("l'annullamento dopo la revoca dell'erogatore non ha autore")
    void annullamentoPerRevoca() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);

        scenario.amministrazione().revocaUtenzaOpt(scenario.banco().identita(), erogatore.id());

        assertEquals(StatoRichiesta.ANNULLATA, scenario.istantanea(id).richiesta().stato());
        assertEquals(new Riga("IN_PROGRAMMAZIONE", "ANNULLATA", null, null), storico(id).getLast());
    }

    @Test
    @DisplayName("una transizione rifiutata non lascia righe nello storico")
    void transizioneRifiutata() {
        UUID id = scenario.richiestaPresaInCarico(scenario.optRichiedente());
        int prima = storico(id).size();

        assertThrows(ConflittoRichiestaException.class,
                () -> scenario.coordinamento().prendiInCarico(scenario.banco().identita(), id));

        assertEquals(prima, storico(id).size());
    }

    @Test
    @DisplayName("una pratica ancora aperta non ha un esito")
    void praticaAperta() {
        UUID id = scenario.richiestaPresaInCarico(scenario.optRichiedente());

        assertThat(storico(id)).hasSize(2);
        assertNull(scenario.istantanea(id).esitoIl());
    }

    @Test
    @DisplayName("una pratica chiusa prima dello storico resta senza esito")
    void esitoPrecedenteAlloStorico() {
        UUID id = scenario.richiestaRifiutata(scenario.optRichiedente());
        // Come le pratiche chiuse prima della V36: nessuna transizione e nessun istante sulla riga (V63).
        jdbc.update("delete from richieste_transizioni where richiesta_id = ? and stato_a = 'RIFIUTATA'", id);
        jdbc.update("update richieste set esito_il = null where id = ?", id);

        assertNull(scenario.istantanea(id).esitoIl());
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
