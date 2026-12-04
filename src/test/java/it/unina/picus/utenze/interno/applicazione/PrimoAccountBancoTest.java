package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.InvioEmail;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.web.OperatoriDiProva;

/**
 * Primo account Banco di un'installazione nuova, su PostgreSQL 17 in Docker: nasce in attesa di attivazione dalla
 * variabile {@code PICUS_BANCO_INIZIALE_EMAIL}, riceve il link monouso che esiste già per OPT e Operatori e, dopo
 * l'attivazione, entra nell'area del Banco. Nessuna password passa dalla configurazione.
 *
 * <p>{@link InvioEmail} è lo stesso spy dei test della #154, così il contesto Spring resta condiviso. Nel contesto la
 * variabile è vuota: il componente non agisce all'avvio e i test lo chiamano direttamente.</p>
 */
@IntegrazionePostgresql
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Primo account Banco dalla configurazione")
class PrimoAccountBancoTest {

    private static final String EMAIL = "primo.banco@picus.test";
    private static final String PASSWORD = "Password-del-primo-Banco-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PrimoAccountBanco primoBanco;
    @Autowired
    private AccountRepository accounts;
    @Autowired
    private AttivazioneUtenzaService attivazione;
    @Autowired
    private ConsegnaLinkAttivazione consegna;
    @Autowired
    private PlatformTransactionManager transazioni;

    @MockitoSpyBean
    private InvioEmail posta;

    private OperatoriDiProva prove;

    @BeforeEach
    void prepara() {
        new DatiSintetici(jdbc).svuota();
        prove = new OperatoriDiProva(mvc, jdbc);
    }

    @Nested
    @DisplayName("Installazione senza account Banco")
    class SenzaBanco {

        @Test
        @DisplayName("Crea il Banco in attesa di attivazione, senza password utilizzabile, e gli consegna il link")
        void creaIlBancoInAttesa() {
            assertThat(primoBanco.inizializza("  Primo.Banco@PICUS.test ")).isTrue();

            UUID id = prove.accountPerEmail(EMAIL);
            assertThat(prove.account(id))
                    .containsEntry("ruolo", "BANCO")
                    .containsEntry("stato", "IN_ATTESA_DI_ATTIVAZIONE");
            assertThat(prove.passwordHash(id)).isNull();
            String link = OperatoriDiProva.ultimoLink(posta, EMAIL, 1);
            assertThat(prove.impronteAttive(id)).containsExactly(OperatoriDiProva.impronta(link));
        }

        @Test
        @DisplayName("Con il link il Banco sceglie la password, accede e apre la propria area")
        void ilLinkAttivaIlBanco() throws Exception {
            primoBanco.inizializza(EMAIL);
            String link = OperatoriDiProva.ultimoLink(posta, EMAIL, 1);

            prove.verificaLink(link).andExpect(status().isOk()).andExpect(jsonPath("$.valido").value(true));
            prove.attiva(link, PASSWORD).andExpect(status().isOk());

            MockHttpSession sessione = prove.sessioneDopoAccesso(EMAIL, PASSWORD);
            mvc.perform(get("/banco/dashboard").session(sessione).with(csrf())).andExpect(status().isOk());
            assertThat(prove.stato(prove.accountPerEmail(EMAIL))).isEqualTo("ATTIVO");
        }

        @Test
        @DisplayName("Il log dice come ottenere il link senza riportare indirizzo né token")
        void logSenzaDatiPersonali(CapturedOutput log) {
            primoBanco.inizializza(EMAIL);
            String link = OperatoriDiProva.ultimoLink(posta, EMAIL, 1);

            // Nei test la posta è simulata: il link non parte e il log indica il rimedio.
            assertThat(log.getOut()).contains("WARN").contains("Primo account Banco creato").contains("nuovo link");
            assertThat(log.getOut()).doesNotContain(EMAIL).doesNotContain(link);
        }
    }

    @Nested
    @DisplayName("Una sola volta")
    class UnaSolaVolta {

        @Test
        @DisplayName("Con un Banco già presente non crea nulla e non spedisce email")
        void bancoGiaPresente() {
            new DatiSintetici(jdbc).banco("Banco esistente");

            assertThat(primoBanco.inizializza(EMAIL)).isFalse();

            assertThat(prove.conta("select count(*) from utenze_account where ruolo = 'BANCO'")).isEqualTo(1);
            assertThat(prove.conta("select count(*) from utenze_account where email = ?", EMAIL)).isZero();
            verify(posta, never()).inviaLinkAttivazione(eq(EMAIL), anyString(), anyString());
        }

        @Test
        @DisplayName("Ripetuto con la variabile ancora impostata, il primo Banco resta l'unico e non riceve altri link")
        void secondoAvvio() {
            primoBanco.inizializza(EMAIL);
            UUID id = prove.accountPerEmail(EMAIL);

            assertThat(primoBanco.inizializza(EMAIL)).isFalse();

            assertThat(prove.tokenEmessi(id)).isEqualTo(1);
            assertThat(OperatoriDiProva.linkConsegnati(posta, EMAIL, 1)).hasSize(1);
        }
    }

    @Nested
    @DisplayName("Configurazione non valida")
    class ConfigurazioneNonValida {

        @Test
        @DisplayName("Un indirizzo non valido ferma l'avvio senza creare account")
        void emailNonValida() {
            assertThatThrownBy(() -> primoBanco.inizializza("non-una-email"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("PICUS_BANCO_INIZIALE_EMAIL");
            assertThat(prove.conta("select count(*) from utenze_account")).isZero();
        }

        @Test
        @DisplayName("Un indirizzo già usato da un account di un altro ruolo ferma l'avvio senza toccarlo")
        void emailDiUnAltroRuolo() {
            UUID opt = prove.inserisciAccount(EMAIL, "OPT", "ATTIVO");

            assertThatThrownBy(() -> primoBanco.inizializza(EMAIL))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("PICUS_BANCO_INIZIALE_EMAIL")
                    .hasMessageNotContaining(EMAIL);
            assertThat(prove.account(opt)).containsEntry("ruolo", "OPT").containsEntry("stato", "ATTIVO");
            assertThat(prove.conta("select count(*) from utenze_account where ruolo = 'BANCO'")).isZero();
        }
    }

    @Nested
    @DisplayName("Avvio dell'applicazione")
    class Avvio {

        @Test
        @DisplayName("Senza variabile l'avvio non crea alcun account")
        void variabileVuota() throws Exception {
            componente("  ").run(null);

            assertThat(prove.conta("select count(*) from utenze_account")).isZero();
        }

        @Test
        @DisplayName("Con la variabile l'avvio crea il primo Banco")
        void variabileImpostata() throws Exception {
            componente(EMAIL).run(null);

            assertThat(prove.account(prove.accountPerEmail(EMAIL))).containsEntry("ruolo", "BANCO");
        }

        private PrimoAccountBanco componente(String emailConfigurata) {
            return new PrimoAccountBanco(accounts, attivazione, consegna, transazioni, emailConfigurata);
        }
    }
}
