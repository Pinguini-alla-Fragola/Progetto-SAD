package it.unina.picus.utenze.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import it.unina.picus.utenze.interno.applicazione.AvvisoSicurezza;

/**
 * L'adattatore usato dalla demo e dallo sviluppo senza SMTP: dice nel log che un'email sarebbe partita, ma non scrive
 * mai l'indirizzo né il token del link, che nel log diventerebbero un accesso all'account.
 */
@Tag("unit")
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Invio delle email simulato: il log non contiene indirizzi né token")
class InvioEmailSimulatoTest {

    private static final String EMAIL = "segreteria@parrocchia.picus.test";
    private static final String NOME = "Parrocchia San Gennaro";
    private static final String TOKEN = "token-segreto-di-prova-0123456789";

    private final InvioEmailSimulato invio = new InvioEmailSimulato();

    @Test
    @DisplayName("Si dichiara simulato, così l'interfaccia può avvisare che le email non partono")
    void simulato() {
        assertThat(invio.isSimulato()).isTrue();
    }

    @Test
    @DisplayName("Il link di attivazione è annunciato senza indirizzo, nome né token")
    void linkAttivazione(CapturedOutput log) {
        invio.inviaLinkAttivazione(EMAIL, NOME, TOKEN);

        assertThat(log.getOut()).contains("Link di attivazione generato in modalità simulata")
                .doesNotContain(EMAIL, NOME, TOKEN);
    }

    @Test
    @DisplayName("Il link di recupero della password è annunciato senza indirizzo, nome né token")
    void linkRecupero(CapturedOutput log) {
        invio.inviaLinkResetPassword(EMAIL, NOME, TOKEN);

        assertThat(log.getOut()).contains("Link di reset generato in modalità simulata")
                .doesNotContain(EMAIL, NOME, TOKEN);
    }

    @Test
    @DisplayName("L'avviso di sicurezza dice quale cambio è avvenuto, senza l'indirizzo")
    void avvisoSicurezza(CapturedOutput log) {
        AvvisoSicurezza avviso = AvvisoSicurezza.values()[0];

        invio.inviaAvvisoSicurezza(EMAIL, avviso);

        assertThat(log.getOut()).contains("Avviso di sicurezza in modalità simulata", avviso.toString())
                .doesNotContain(EMAIL);
    }
}
