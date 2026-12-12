package it.unina.picus.rendicontazioneremota.interno.applicazione;

import static it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre.COMPLETATO;
import static it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre.RIAPERTO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.CambioTrimestre;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Avvisi del trimestre che arrivano dal servizio, su PostgreSQL con V84: un avviso per passaggio e per account del
 * Banco, nessun doppione per un messaggio ripetuto, nessun avviso per un passaggio superato, e gli avvisi scritti dal
 * percorso locale valgono come primo passaggio.
 */
@IntegrazionePostgresql
@DisplayName("Avvisi dei passaggi del trimestre dal servizio della rendicontazione")
class PassaggiTrimestreIntegrazioneTest {

    private static final int ANNO = 2026;
    private static final int TRIMESTRE = 3;

    @Autowired
    private EventiRendicontazione eventi;
    @Autowired
    private NotificheMonitoraggioApi notifiche;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate transazioni;

    private DatiSintetici dati;
    private UUID banco;
    private UUID secondoBanco;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        banco = dati.banco("Banco");
        secondoBanco = dati.banco("Banco due");
        UUID revocato = dati.banco("Banco revocato");
        dati.impostaStatoAccount(revocato, "REVOCATO");
        dati.operatore("Marco Esposito", "INTERNO_BANCO", "napoli", false);
    }

    @AfterEach
    void pulisci() {
        dati.svuota();
    }

    @Test
    @DisplayName("Completo, riaperto e di nuovo completo: tre avvisi per ogni Banco attivo, con il loro progressivo")
    void treAvvisi() {
        assertThat(elabora(UUID.randomUUID(), COMPLETATO, 1)).isTrue();
        assertThat(elabora(UUID.randomUUID(), RIAPERTO, 2)).isTrue();
        assertThat(elabora(UUID.randomUUID(), COMPLETATO, 3)).isTrue();

        assertThat(avvisi()).containsExactly(
                "SCHEDE_TRIMESTRE_COMPLETE 1 " + banco, "SCHEDE_TRIMESTRE_COMPLETE 1 " + secondoBanco,
                "SCHEDE_TRIMESTRE_RIAPERTO 2 " + banco, "SCHEDE_TRIMESTRE_RIAPERTO 2 " + secondoBanco,
                "SCHEDE_TRIMESTRE_COMPLETE 3 " + banco, "SCHEDE_TRIMESTRE_COMPLETE 3 " + secondoBanco);
    }

    @Test
    @DisplayName("Un messaggio consegnato di nuovo non produce un secondo avviso")
    void messaggioRipetuto() {
        UUID messaggio = UUID.randomUUID();
        assertThat(elabora(messaggio, COMPLETATO, 1)).isTrue();
        assertThat(elabora(messaggio, COMPLETATO, 1)).isFalse();
        assertThat(elabora(UUID.randomUUID(), COMPLETATO, 1)).isTrue();

        assertThat(avvisi()).hasSize(2);
        assertThat(jdbc.queryForObject("select count(*) from rendicontazione_messaggi_ricevuti where id = ?",
                Long.class, messaggio)).isOne();
    }

    @Test
    @DisplayName("Un passaggio arrivato dopo uno più recente non crea avvisi, ma il messaggio risulta elaborato")
    void fuoriOrdine() {
        assertThat(elabora(UUID.randomUUID(), COMPLETATO, 3)).isTrue();
        assertThat(elabora(UUID.randomUUID(), RIAPERTO, 2)).isTrue();
        assertThat(elabora(UUID.randomUUID(), COMPLETATO, 1)).isTrue();

        assertThat(avvisi()).containsExactly(
                "SCHEDE_TRIMESTRE_COMPLETE 3 " + banco, "SCHEDE_TRIMESTRE_COMPLETE 3 " + secondoBanco);
        assertThat(jdbc.queryForObject("select count(*) from rendicontazione_messaggi_ricevuti", Long.class))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("L'avviso scritto dal percorso locale vale come primo passaggio: il servizio non lo ripete")
    void dopoIlPercorsoLocale() {
        transazioni.executeWithoutResult(stato -> notifiche.notificaSchedeComplete(ANNO, TRIMESTRE));
        transazioni.executeWithoutResult(stato -> notifiche.notificaSchedeComplete(ANNO, TRIMESTRE));
        assertThat(avvisi()).hasSize(2);

        assertThat(elabora(UUID.randomUUID(), COMPLETATO, 1)).isTrue();
        assertThat(avvisi()).hasSize(2);

        assertThat(elabora(UUID.randomUUID(), RIAPERTO, 2)).isTrue();
        assertThat(avvisi()).containsExactly(
                "SCHEDE_TRIMESTRE_COMPLETE 1 " + banco, "SCHEDE_TRIMESTRE_COMPLETE 1 " + secondoBanco,
                "SCHEDE_TRIMESTRE_RIAPERTO 2 " + banco, "SCHEDE_TRIMESTRE_RIAPERTO 2 " + secondoBanco);
    }

    @Test
    @DisplayName("Ogni trimestre ha i suoi progressivi")
    void trimestriSeparati() {
        assertThat(elabora(UUID.randomUUID(), COMPLETATO, 2)).isTrue();
        eventi.elabora(UUID.randomUUID(), new CambioTrimestre(COMPLETATO, ANNO, TRIMESTRE + 1, 1));

        assertThat(avvisi()).hasSize(2);
        assertThat(jdbc.queryForObject("select count(*) from comunicazioni_avvisi_operativi"
                + " where anno = ? and trimestre = ?", Long.class, ANNO, TRIMESTRE + 1)).isEqualTo(2);
    }

    @Test
    @DisplayName("Un passaggio non valido annulla tutto: il messaggio non risulta ricevuto e si potrà riprovare")
    void passaggioNonValido() {
        UUID messaggio = UUID.randomUUID();
        assertThatThrownBy(() -> elabora(messaggio, COMPLETATO, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> eventi.elabora(UUID.randomUUID(), new CambioTrimestre(COMPLETATO, ANNO, 5, 1)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(avvisi()).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from rendicontazione_messaggi_ricevuti", Long.class))
                .isZero();
    }

    @Test
    @DisplayName("Il vincolo di V84 rifiuta un progressivo nullo o negativo")
    void vincoloProgressivo() {
        elabora(UUID.randomUUID(), COMPLETATO, 1);
        assertThatThrownBy(() -> jdbc.update("update comunicazioni_avvisi_operativi set progressivo = 0"))
                .hasMessageContaining("ck_comunicazioni_avvisi_operativi_progressivo");
    }

    private boolean elabora(UUID messaggio, NotificheMonitoraggioApi.PassaggioTrimestre passaggio, int progressivo) {
        return eventi.elabora(messaggio, new CambioTrimestre(passaggio, ANNO, TRIMESTRE, progressivo));
    }

    private List<String> avvisi() {
        return jdbc.queryForList("""
                select tipo || ' ' || progressivo || ' ' || destinatario_id from comunicazioni_avvisi_operativi
                where anno = ? and trimestre = ? order by progressivo, destinatario_id = ?, destinatario_id
                """, String.class, ANNO, TRIMESTRE, secondoBanco);
    }
}
