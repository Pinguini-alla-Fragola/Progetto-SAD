package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.RiattivazioneUtenze;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Evento {@code AccountAggiornato} nell'outbox: una fotografia completa dopo ogni cambio di stato, nome o riferimento
 * di un account OPT od operatore, scritta nella stessa transazione e solo se la transazione si conferma.
 */
@IntegrazionePostgresql
@DisplayName("Utenze: evento AccountAggiornato nell'outbox")
class EventiAccountAggiornatoPostgresTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager gestore;

    @Autowired
    private AccountRepository account;

    @Autowired
    private AmministrazioneUtenze amministrazione;

    @Autowired
    private RiattivazioneUtenze riattivazione;

    @Autowired
    private JsonMapper json;

    private DatiSintetici dati;
    private TransactionTemplate transazione;
    private IdentitaAutenticata banco;

    @BeforeEach
    void prepara() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        transazione = new TransactionTemplate(gestore);
        banco = new IdentitaAutenticata(dati.banco("Banco di prova"), RuoloUtente.BANCO);
    }

    @AfterEach
    void pulisci() {
        dati.svuota();
    }

    @Test
    @DisplayName("Creazione di un operatore: un evento con la fotografia completa e la sua sequenza")
    void creazione() {
        UUID id = transazione.execute(stato -> {
            AccountJpa nuovo = account.save(
                    AccountJpa.inAttesaDiAttivazione("nuovo@example.org", "Mario Rossi", RuoloUtente.OPERATORE));
            return nuovo.getId();
        });

        List<JsonNode> eventi = eventi(id);
        assertThat(eventi).hasSize(1);
        JsonNode fotografia = eventi.getFirst();
        assertThat(fotografia.get("accountId").asString()).isEqualTo(id.toString());
        assertThat(fotografia.get("ruolo").asString()).isEqualTo("OPERATORE");
        assertThat(fotografia.get("stato").asString()).isEqualTo("IN_ATTESA_DI_ATTIVAZIONE");
        assertThat(fotografia.get("nome").asString()).isEqualTo("Mario Rossi");
        assertThat(fotografia.get("riferimento").isNull()).isTrue();
        assertThat(fotografia.get("sequenza").asLong()).isEqualTo(sequenze(id).getFirst());
    }

    @Test
    @DisplayName("Revoca dal Banco: un evento con stato REVOCATO e la tipologia come riferimento")
    void revoca() {
        UUID operatore = dati.operatore("Anna Bianchi", "ESTERNO_PAGATO_BANCO", "napoli", false);

        amministrazione.revocaUtenzaOperatore(banco, operatore);

        List<JsonNode> eventi = eventi(operatore);
        assertThat(eventi).hasSize(1);
        assertThat(eventi.getFirst().get("stato").asString()).isEqualTo("REVOCATO");
        assertThat(eventi.getFirst().get("riferimento").asString()).isEqualTo("ESTERNO_PAGATO_BANCO");
    }

    @Test
    @DisplayName("Revoca e riattivazione: due eventi in ordine di sequenza, l'ultimo con lo stato di nuovo attivo")
    void riattivazione() {
        UUID opt = dati.opt("OPT Centro Ascolto", "napoli");
        amministrazione.revocaUtenzaOpt(banco, opt);

        riattivazione.riattiva(banco, opt, RuoloUtente.OPT);

        List<JsonNode> eventi = eventi(opt);
        assertThat(eventi).hasSize(2);
        assertThat(eventi.get(0).get("stato").asString()).isEqualTo("REVOCATO");
        assertThat(eventi.get(1).get("stato").asString()).isNotEqualTo("REVOCATO");
        assertThat(eventi.get(1).get("ruolo").asString()).isEqualTo("OPT");
        assertThat(eventi.get(1).get("sequenza").asLong()).isGreaterThan(eventi.get(0).get("sequenza").asLong());
    }

    @Test
    @DisplayName("Due cambi di nome nella stessa transazione, con una scrittura in mezzo: un solo evento con l'ultimo")
    void unEventoPerAccountPerTransazione() {
        UUID operatore = dati.operatore("Luca Verdi", "INTERNO_BANCO", "napoli", false);

        transazione.executeWithoutResult(stato -> {
            account.findById(operatore).orElseThrow().rinomina("Luca Verdi Bis");
            account.flush();
            account.findById(operatore).orElseThrow().rinomina("Luca Verdi Neri");
        });

        List<JsonNode> eventi = eventi(operatore);
        assertThat(eventi).hasSize(1);
        assertThat(eventi.getFirst().get("nome").asString()).isEqualTo("Luca Verdi Neri");
    }

    @Test
    @DisplayName("Un cambio che i servizi non replicano (dati scaduti) non produce eventi")
    void cambioNonReplicato() {
        UUID operatore = dati.operatore("Sara Neri", "INTERNO_BANCO", "napoli", false);

        transazione.executeWithoutResult(stato ->
                account.findById(operatore).orElseThrow().segnaDatiScadutiFinoA(Instant.parse("2026-01-01T00:00:00Z")));

        assertThat(eventi(operatore)).isEmpty();
    }

    @Test
    @DisplayName("Transazione annullata: nessun evento")
    void rollback() {
        UUID operatore = dati.operatore("Paolo Gialli", "INTERNO_BANCO", "napoli", false);

        assertThatThrownBy(() -> transazione.executeWithoutResult(stato -> {
            account.findById(operatore).orElseThrow().rinomina("Paolo Gialli Bis");
            account.flush();
            throw new IllegalStateException("annullata");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(eventi(operatore)).isEmpty();
    }

    @Test
    @DisplayName("Un account del Banco non è un compilatore: nessun evento")
    void bancoEscluso() {
        transazione.executeWithoutResult(stato -> account.findById(banco.accountId()).orElseThrow().rinomina("Banco 2"));

        assertThat(eventi(banco.accountId())).isEmpty();
    }

    private List<JsonNode> eventi(UUID accountId) {
        return jdbc.queryForList("""
                        select cast(dati as text) from outbox_eventi
                         where tipo = 'utenze.AccountAggiornato' and chiave = ? order by sequenza
                        """, String.class, accountId.toString()).stream()
                .map(json::readTree)
                .toList();
    }

    private List<Long> sequenze(UUID accountId) {
        return jdbc.queryForList("select sequenza from outbox_eventi where chiave = ? order by sequenza", Long.class,
                accountId.toString());
    }
}
