package it.unina.picus.registro.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.FiltroRegistro;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Totale delle voci del registro quando non basta la pagina letta: una prima pagina piena o una pagina successiva
 * chiedono il conteggio a PostgreSQL, con gli stessi criteri della ricerca.
 */
@IntegrazionePostgresql
@DisplayName("Registro delle operazioni: totale delle voci oltre la prima pagina")
class ConsultazioneRegistroPaginataTest {

    private static final Instant INIZIO = Instant.parse("2026-12-01T09:00:00Z");
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final Paginazione PRIMA_DA_DUE = new Paginazione(0, 2);
    private static final Paginazione SECONDA_DA_DUE = new Paginazione(1, 2);

    @Autowired
    private ArchivioRegistro archivio;

    @Autowired
    private ConsultazioneRegistro consultazione;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepara() {
        new DatiSintetici(jdbc).svuota();
        // Cinque voci: tre accessi riusciti e due negati, un minuto l'una dall'altra.
        aggiungi(0, EsitoOperazione.RIUSCITA);
        aggiungi(1, EsitoOperazione.NEGATA);
        aggiungi(2, EsitoOperazione.RIUSCITA);
        aggiungi(3, EsitoOperazione.NEGATA);
        aggiungi(4, EsitoOperazione.RIUSCITA);
    }

    @Test
    @DisplayName("Una prima pagina piena conta tutte le voci, con e senza filtro sull'esito")
    void primaPaginaPiena() {
        Pagina<VoceConsultata> tutte = consultazione.consulta(BANCO, FiltroRegistro.TUTTO, PRIMA_DA_DUE);
        Pagina<VoceConsultata> riuscite = consultazione.consulta(BANCO, soloEsito(EsitoOperazione.RIUSCITA),
                PRIMA_DA_DUE);

        assertThat(tutte.elementi()).hasSize(2);
        assertThat(tutte.totale()).isEqualTo(5);
        assertThat(riuscite.elementi()).extracting(VoceConsultata::esito)
                .containsOnly(EsitoOperazione.RIUSCITA).hasSize(2);
        assertThat(riuscite.totale()).isEqualTo(3);
    }

    @Test
    @DisplayName("Una pagina successiva conta tutte le voci anche se non è piena")
    void paginaSuccessiva() {
        Pagina<VoceConsultata> negate = consultazione.consulta(BANCO, soloEsito(EsitoOperazione.NEGATA),
                SECONDA_DA_DUE);
        Pagina<VoceConsultata> tutte = consultazione.consulta(BANCO, FiltroRegistro.TUTTO, SECONDA_DA_DUE);

        assertThat(negate.elementi()).as("le due negate stanno nella prima pagina").isEmpty();
        assertThat(negate.totale()).isEqualTo(2);
        assertThat(tutte.elementi()).extracting(VoceConsultata::istante)
                .as("dalla più recente: terza e seconda voce più nuove")
                .containsExactly(INIZIO.plusSeconds(120), INIZIO.plusSeconds(60));
        assertThat(tutte.totale()).isEqualTo(5);
    }

    @Test
    @DisplayName("Il conteggio dell'archivio applica i criteri di periodo e di operazione")
    void contaConICriteri() {
        FiltroRegistro periodo = new FiltroRegistro(INIZIO.plusSeconds(60), INIZIO.plusSeconds(180), null, null,
                null, null);
        FiltroRegistro altraOperazione = new FiltroRegistro(null, null, Set.of("LOGOUT"), null, null, null);

        assertThat(archivio.conta(FiltroRegistro.TUTTO)).isEqualTo(5);
        assertThat(archivio.conta(periodo)).as("dal secondo minuto incluso al quarto escluso").isEqualTo(2);
        assertThat(archivio.conta(altraOperazione)).isZero();
    }

    private void aggiungi(int minuto, EsitoOperazione esito) {
        archivio.aggiungi(new VoceRegistro(INIZIO.plusSeconds(60L * minuto), "LOGIN", esito, null, null, null, null));
    }

    private static FiltroRegistro soloEsito(EsitoOperazione esito) {
        return new FiltroRegistro(null, null, null, Set.of(esito), null, null);
    }
}
