package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import it.unina.picus.shared.InvioEmail;
import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Avvio con il profilo demo e {@code PICUS_BANCO_INIZIALE_EMAIL} impostata, come quando il launcher della demo eredita
 * la variabile dallo stesso {@code .env} dello stack di esercizio. Il primo account Banco riguarda solo l'esercizio:
 * nella demo il Banco è quello di prova e nessun link parte verso l'indirizzo configurato.
 *
 * <p>Contesto proprio, con il suo container PostgreSQL 17: il profilo demo crea gli account di prova all'avvio.</p>
 */
@SpringBootTest(properties = {
        "picus.utenze.banco-iniziale.email=primo.banco@picus.test",
        "PICUS_DEMO_PASSWORD=Password-demo-di-prova-1"})
@ActiveProfiles("demo")
@Import(PostgresqlDiProva.class)
@DisplayName("Primo account Banco con il profilo demo")
class PrimoAccountBancoDemoTest {

    private static final String EMAIL = "primo.banco@picus.test";

    @Autowired
    private ApplicationContext contesto;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private InvioEmail posta;

    @Test
    @DisplayName("Con la variabile impostata la demo non crea il Banco configurato e non spedisce il link")
    void demoIgnoraLaVariabile() {
        assertThat(contesto.getBeansOfType(PrimoAccountBanco.class)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from utenze_account where email = ?", Integer.class, EMAIL))
                .isZero();
        assertThat(jdbc.queryForList("select email from utenze_account where ruolo = 'BANCO'", String.class))
                .containsExactly("banco@picus.test");
        verify(posta, never()).inviaLinkAttivazione(eq(EMAIL), anyString(), anyString());
    }
}
