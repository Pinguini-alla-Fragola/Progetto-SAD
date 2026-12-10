package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;

import it.unina.picus.shared.AvvisoSicurezza;
import it.unina.picus.shared.InvioEmail;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;

/** Esiti della consegna del link di attivazione e traccia nel log degli invii non riusciti, senza dati personali. */
@Tag("unit")
@DisplayName("Consegna del link di attivazione: esito e log degli errori")
@ExtendWith(OutputCaptureExtension.class)
class ConsegnaLinkAttivazioneTest {

    private static final String EMAIL = "destinatario.riservato@picus.test";
    private static final String TOKEN = "token-riservato-123";
    private static final DatiInvioAttivazione DATI = new DatiInvioAttivazione(EMAIL, "Nome Riservato", TOKEN);

    @Test
    @DisplayName("Posta accettata: esito inviato, nessun avviso")
    void invioRiuscito(CapturedOutput log) {
        var consegna = new ConsegnaLinkAttivazione(new PostaFinta(null));

        assertThat(consegna.consegna(DATI)).isEqualTo(ConsegnaLinkAttivazione.Esito.INVIATO);
        assertThat(log.getOut()).doesNotContain("Consegna del link di attivazione");
    }

    static Stream<Arguments> erroriDiInvio() {
        return Stream.of(
                // server di posta in errore: avviso con il solo tipo di errore
                Arguments.of(new MailSendException("Invalid Addresses: " + EMAIL), "WARN", "MailSendException"),
                // errore inatteso, per esempio un difetto del modello: errore nel log
                Arguments.of(new NullPointerException(EMAIL), "ERROR", "NullPointerException"));
    }

    @ParameterizedTest(name = "{2}: esito non riuscito, livello {1} nel log")
    @MethodSource("erroriDiInvio")
    @DisplayName("Invio in errore: esito non riuscito e traccia nel log con il solo tipo di errore")
    void invioInErrore(RuntimeException errore, String livello, String tipoErrore, CapturedOutput log) {
        var consegna = new ConsegnaLinkAttivazione(new PostaFinta(errore));

        assertThat(consegna.consegna(DATI)).isEqualTo(ConsegnaLinkAttivazione.Esito.NON_RIUSCITO);
        assertThat(log.getOut())
                .contains(livello, "Consegna del link di attivazione non riuscita", tipoErrore)
                .doesNotContain(EMAIL, TOKEN, "Nome Riservato");
    }

    /** Fake manuale della posta: accetta l'email o lancia l'errore indicato. */
    private record PostaFinta(RuntimeException errore) implements InvioEmail {

        @Override
        public void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
            if (errore != null) {
                throw errore;
            }
        }

        @Override
        public void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
            throw new AssertionError("la consegna dell'attivazione non invia link di recupero");
        }
        @Override
        public void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso) {
            throw new AssertionError("la consegna dell'attivazione non invia avvisi di sicurezza");
        }
    }
}
