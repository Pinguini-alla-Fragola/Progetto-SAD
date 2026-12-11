package it.unina.picus.utenze.interno.integrazioni;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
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
@DisplayName("Email di avviso dopo un cambio delle credenziali")
class EmailAvvisoSicurezzaTest {

    private static final String ACCESSO = "https://picus.test/login";

    @ParameterizedTest(name = "{0}: pulsante verso l'accesso, nessun token, indirizzo dell'account")
    @EnumSource(AvvisoSicurezza.class)
    void senzaLinkDAzione(AvvisoSicurezza avviso) {
        ModelloEmailLink.Contenuto email = ModelloEmailAvviso.di(avviso, "mario.rossi@picus.test", ACCESSO);

        for (String corpo : List.of(email.testo(), email.html())) {
            assertTrue(corpo.contains(ACCESSO), "pagina di accesso assente");
            assertFalse(corpo.contains("token"), "un avviso non porta token");
            assertTrue(corpo.contains("mario.rossi@picus.test"), "indirizzo assente");
        }
        assertTrue(email.testo().contains("Apri PICUS:\n" + ACCESSO));
    }

    @Test
    @DisplayName("Passkey aggiunta: oggetto e invito al recupero se non l'ha fatto il titolare")
    void passkeyAggiunta() {
        ModelloEmailLink.Contenuto email =
                ModelloEmailAvviso.di(AvvisoSicurezza.PASSKEY_AGGIUNTA, "a@picus.test", ACCESSO);

        assertEquals("Nuova passkey sul tuo account PICUS", email.oggetto());
        assertTrue(email.testo().startsWith("Sul tuo account PICUS è stata aggiunta una passkey.\n\n"));
        assertTrue(email.testo().contains("«Password dimenticata?»"));
    }

    @Test
    @DisplayName("Email cambiata: l'avviso rimanda al Banco, non al recupero che arriverebbe al nuovo indirizzo")
    void emailCambiata() {
        ModelloEmailLink.Contenuto email =
                ModelloEmailAvviso.di(AvvisoSicurezza.EMAIL_CAMBIATA, "vecchia@picus.test", ACCESSO);

        assertEquals("Email di accesso a PICUS cambiata", email.oggetto());
        assertTrue(email.testo().contains("Non te lo aspettavi? Contatta il Banco."));
        assertFalse(email.testo().contains("Password dimenticata"));
    }

    @Test
    @DisplayName("L'indirizzo è reso sicuro per l'HTML")
    void htmlSicuro() {
        ModelloEmailLink.Contenuto email =
                ModelloEmailAvviso.di(AvvisoSicurezza.PASSKEY_RIMOSSA, "<b>x</b>@picus.test", ACCESSO);

        assertFalse(email.html().contains("<b>x</b>"));
        assertTrue(email.html().contains("&lt;b&gt;x&lt;/b&gt;@picus.test"));
    }

    @Test
    @DisplayName("L'adattatore SMTP spedisce l'avviso all'indirizzo, con la pagina di accesso dell'applicazione")
    void spedizioneSmtp() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test/", "noreply@picus.test", "PICUS"), Duration.ofHours(72));

        adattatore.inviaAvvisoSicurezza("mario.rossi@picus.test", AvvisoSicurezza.PASSWORD_REIMPOSTATA);

        assertEquals(1, posta.trattenute.size());
        MimeMessage messaggio = posta.trattenute.get(0);
        assertEquals("Password di PICUS cambiata", messaggio.getSubject());
        assertEquals(new InternetAddress("mario.rossi@picus.test"), messaggio.getAllRecipients()[0]);
    }

    @Test
    @DisplayName("Un errore del server di posta arriva a chi chiama come IllegalStateException")
    void erroreSmtp() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.guasta = true;
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"), Duration.ofHours(72));

        assertThrows(IllegalStateException.class,
                () -> adattatore.inviaAvvisoSicurezza("a@picus.test", AvvisoSicurezza.PASSKEY_AGGIUNTA));
    }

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
