package it.unina.picus.catalogo.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import it.unina.picus.catalogo.api.CatalogoApi.DatiMisura;
import it.unina.picus.catalogo.interno.dominio.CodiceMisuraDuplicatoException;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Un codice di misura già usato è un conflitto previsto (409 per il Banco), non un guasto: PostgreSQL non deve
 * sollevare la violazione dell'indice univoco e Hibernate non deve scriverla nei log come errore SQL (#211).
 */
@IntegrazionePostgresql
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("#211 Codice di misura già usato: conflitto senza errori di violazione nei log")
class CodiceGiaUsatoSenzaErroriNeiLogTest {

    private static final String CODICI_DI_PROVA = "('T11', 'T12')";

    @Autowired
    private ServizioGestioneCatalogo gestione;

    @Autowired
    private JdbcTemplate jdbc;

    private IdentitaAutenticata banco;

    @BeforeEach
    void prepara() {
        ripulisci();
        banco = new IdentitaAutenticata(new DatiSintetici(jdbc).banco("Banco di prova #211"), RuoloUtente.BANCO);
    }

    @AfterEach
    void ripulisci() {
        new DatiSintetici(jdbc).svuota();
        jdbc.update("delete from catalogo_misure where upper(codice) in " + CODICI_DI_PROVA);
    }

    @Test
    @DisplayName("Creazione con un codice già usato, maiuscole a parte: conflitto, una sola misura e log puliti")
    void creazione(CapturedOutput log) {
        gestione.creaMisura(banco, new DatiMisura("T11", "Nome alfa", "Descrizione", false));

        assertThatThrownBy(() -> gestione.creaMisura(banco, new DatiMisura("t11", "Nome beta", "Descrizione", true)))
                .isExactlyInstanceOf(CodiceMisuraDuplicatoException.class);

        assertThat(jdbc.queryForList("select nome from catalogo_misure where upper(codice) = 'T11'", String.class))
                .containsExactly("Nome alfa");
        assertLogSenzaViolazioni(log);
    }

    @Test
    @DisplayName("Creazione con la chiave primaria occupata: errore che emerge, non un codice duplicato")
    void chiavePrimariaOccupata() {
        // Sequenza rimasta indietro dopo un inserimento con identificativo esplicito.
        long ultimo = jdbc.queryForObject("select nextval(pg_get_serial_sequence('catalogo_misure', 'id'))",
                Long.class);
        jdbc.update("insert into catalogo_misure (id, codice, nome, descrizione) values (?, 'T12', 'Nome', 'D')",
                ultimo + 1);

        assertThatThrownBy(() -> gestione.creaMisura(banco, new DatiMisura("T11", "Nome alfa", "Descrizione", false)))
                .isExactlyInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chiave primaria");

        assertThat(jdbc.queryForObject("select count(*) from catalogo_misure where upper(codice) = 'T11'",
                Integer.class)).isZero();
    }

    @Test
    @DisplayName("Modifica verso il codice di un'altra misura: conflitto, misura invariata e log puliti")
    void modifica(CapturedOutput log) {
        gestione.creaMisura(banco, new DatiMisura("T11", "Nome alfa", "Descrizione", false));
        long id = gestione.creaMisura(banco, new DatiMisura("T12", "Nome beta", "Descrizione", false)).id();

        assertThatThrownBy(() -> gestione.aggiornaMisura(banco, id,
                new DatiMisura("t11", "Nome cambiato", "Descrizione", false), true, null))
                .isExactlyInstanceOf(CodiceMisuraDuplicatoException.class);

        assertThat(jdbc.queryForObject("select codice || '|' || nome from catalogo_misure where id = ?",
                String.class, id)).isEqualTo("T12|Nome beta");
        assertLogSenzaViolazioni(log);
    }

    @Test
    @DisplayName("Modifica che tiene il proprio codice, anche cambiando le maiuscole: salvata")
    void proprioCodice() {
        long id = gestione.creaMisura(banco, new DatiMisura("T11", "Nome alfa", "Descrizione", false)).id();

        var salvata = gestione.aggiornaMisura(banco, id, new DatiMisura("t11", "Nome nuovo", "Descrizione", true),
                true, null);

        assertThat(salvata.id()).isEqualTo(id);
        assertThat(jdbc.queryForObject("select codice || '|' || nome || '|' || erogabile_a_distanza "
                + "from catalogo_misure where id = ?", String.class, id)).isEqualTo("t11|Nome nuovo|true");
    }

    private static void assertLogSenzaViolazioni(CapturedOutput log) {
        assertThat(log.getAll()).doesNotContain("23505", "duplicate key", "SqlExceptionHelper", "jdbc.error");
    }
}
