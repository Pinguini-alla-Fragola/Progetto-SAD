package it.unina.picus.utenze.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import it.unina.picus.shared.ModelloEmailLink;
import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.interno.applicazione.AvvisoSicurezza;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/*
Email di avviso dopo un cambio delle credenziali (SEC-111): testi senza token né azioni da confermare, pulsante verso
la sola pagina di accesso, spedizione con l'adattatore SMTP verso un server finto che trattiene i messaggi.
*/
@Tag("unit")
@DisplayName("Email di avviso dopo un cambio delle credenziali")
class EmailAvvisoSicurezzaTest {

    private static final String ACCESSO = "https://picus.test/login";
    private static final Duration VALIDITA_ATTIVAZIONE = Duration.ofHours(72);

    @ParameterizedTest(name = "{0}: pulsante verso l'accesso, nessun token, indirizzo dell'account")
    @EnumSource(AvvisoSicurezza.class)
    void senzaLinkDAzione(AvvisoSicurezza avviso) {
        ModelloEmailLink.Contenuto email = ModelloEmailAvviso.di(avviso, "mario.rossi@picus.test", ACCESSO);

        assertThat(List.of(email.testo(), email.html()))
                .as("testo e HTML: pagina di accesso e indirizzo, mai un token")
                .allSatisfy(corpo -> assertThat(corpo).contains(ACCESSO, "mario.rossi@picus.test")
                        .doesNotContain("token"));
        assertThat(email.testo()).contains("Apri PICUS:\n" + ACCESSO);
    }

    @Test
    @DisplayName("Passkey aggiunta: oggetto e invito al recupero se non l'ha fatto il titolare")
    void passkeyAggiunta() {
        ModelloEmailLink.Contenuto email =
                ModelloEmailAvviso.di(AvvisoSicurezza.PASSKEY_AGGIUNTA, "a@picus.test", ACCESSO);

        assertThat(email.oggetto()).isEqualTo("Nuova passkey sul tuo account PICUS");
        assertThat(email.testo()).startsWith("Sul tuo account PICUS è stata aggiunta una passkey.\n\n")
                .contains("«Password dimenticata?»");
    }

    @Test
    @DisplayName("Email cambiata: l'avviso rimanda al Banco, non al recupero che arriverebbe al nuovo indirizzo")
    void emailCambiata() {
        ModelloEmailLink.Contenuto email =
                ModelloEmailAvviso.di(AvvisoSicurezza.EMAIL_CAMBIATA, "vecchia@picus.test", ACCESSO);

        assertThat(email.oggetto()).isEqualTo("Email di accesso a PICUS cambiata");
        assertThat(email.testo()).contains("Non te lo aspettavi? Contatta il Banco.")
                .doesNotContain("Password dimenticata");
    }

    @Test
    @DisplayName("L'indirizzo è reso sicuro per l'HTML")
    void htmlSicuro() {
        ModelloEmailLink.Contenuto email =
                ModelloEmailAvviso.di(AvvisoSicurezza.PASSKEY_RIMOSSA, "<b>x</b>@picus.test", ACCESSO);

        assertThat(email.html()).contains("&lt;b&gt;x&lt;/b&gt;@picus.test").doesNotContain("<b>x</b>");
    }

    @Test
    @DisplayName("L'adattatore SMTP spedisce l'avviso all'indirizzo, con la pagina di accesso dell'applicazione")
    void spedizioneSmtp() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test/", "noreply@picus.test", "PICUS"), VALIDITA_ATTIVAZIONE);

        adattatore.inviaAvvisoSicurezza("mario.rossi@picus.test", AvvisoSicurezza.PASSWORD_REIMPOSTATA);

        assertThat(posta.trattenute).hasSize(1);
        MimeMessage messaggio = posta.trattenute.get(0);
        assertThat(messaggio.getSubject()).isEqualTo("Password di PICUS cambiata");
        assertThat(messaggio.getAllRecipients()).containsExactly(new InternetAddress("mario.rossi@picus.test"));
    }

    @Test
    @DisplayName("Un errore del server di posta arriva a chi chiama come IllegalStateException")
    void erroreSmtp() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.guasta = true;
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"), VALIDITA_ATTIVAZIONE);

        assertThatThrownBy(() -> adattatore.inviaAvvisoSicurezza("a@picus.test", AvvisoSicurezza.PASSKEY_AGGIUNTA))
                .isInstanceOf(IllegalStateException.class);
    }

    /** Server di posta finto: costruisce i messaggi veri ma li trattiene, oppure li rifiuta se guasto. */
    private static final class PostaTrattenuta extends JavaMailSenderImpl {
        final List<MimeMessage> trattenute = new ArrayList<>();
        boolean guasta;

        @Override
        protected void doSend(MimeMessage[] messaggi, Object[] originali) {
            if (guasta) {
                throw new MailSendException("connessione rifiutata");
            }
            trattenute.addAll(List.of(messaggi));
        }
    }
}
