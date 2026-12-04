package it.unina.picus.catalogo.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;

/**
 * Ricerca per nome di misure e comuni su PostgreSQL: serve agli elenchi paginati degli altri moduli, che registrano solo
 * l'identificativo della misura o il codice del comune.
 */
@IntegrazionePostgresql
@DisplayName("Ricerca per nome di misure e comuni su PostgreSQL")
class RicercaPerNomeCatalogoPostgresTest {

    @Autowired
    private ConsultazioneCatalogoApi catalogo;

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
        new TransactionTemplate(transazioni).executeWithoutResult(stato -> new DatiSintetici(jdbc).svuota());
    }

    @Test
    @DisplayName("Le misure si trovano per parte del nome senza distinguere le maiuscole, anche se disattivate")
    void misure() {
        long ascolto = dati.misura("M01");
        long psicologico = dati.misura("M04");
        jdbc.update("update catalogo_misure set attiva = false where id = ?", psicologico);

        assertThat(catalogo.cercaMisurePerNome("ASCOLTO")).containsExactly(ascolto);
        assertThat(catalogo.cercaMisurePerNome("psicolog")).containsExactly(psicologico);
        assertThat(catalogo.cercaMisurePerNome("sostegno")).contains(psicologico, dati.misura("M07"), dati.misura("M08"))
                .doesNotContain(ascolto);
        assertThat(catalogo.cercaMisurePerNome("nessuna misura così")).isEmpty();
    }

    @Test
    @DisplayName("I comuni si trovano per parte del nome; i caratteri jolly di like restano letterali")
    void comuni() {
        assertThat(catalogo.cercaComuniPerNome("pozzuol")).containsExactly("pozzuoli");
        assertThat(catalogo.cercaComuniPerNome("di napoli")).isNotEmpty().doesNotContain("napoli");
        assertThat(catalogo.cercaComuniPerNome("%")).isEmpty();
        assertThat(catalogo.cercaMisurePerNome("_")).isEmpty();
    }

    @Test
    @DisplayName("I nomi si trovano senza distinguere gli accenti, scritti o no")
    void senzaAccenti() {
        assertThat(catalogo.cercaComuniPerNome("CARITA")).containsExactly("063090");
        assertThat(catalogo.cercaComuniPerNome("carità")).containsExactly("063090");
        assertThat(catalogo.cercaComuniPerNome("pòzzuoli")).containsExactly("pozzuoli");
    }
}
