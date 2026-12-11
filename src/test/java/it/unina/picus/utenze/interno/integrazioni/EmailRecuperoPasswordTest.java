package it.unina.picus.utenze.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/*
Email del recupero password (US #33, AC1): testo del messaggio (ModelloEmailLink) e spedizione con l'adattatore SMTP.
Testi e impaginazione sono quelli approvati per le email di PICUS: oggetto breve, indirizzo dell'account in evidenza.
Il server di posta è sostituito da un JavaMailSenderImpl che trattiene i messaggi invece di spedirli: il messaggio
costruito è quello vero, con destinatario, oggetto e le due versioni del corpo.
*/
@Tag("unit")
@DisplayName("Email con il link di recupero password")
class EmailRecuperoPasswordTest {

    private static final String LINK = "https://picus.test/recupera#token=abc_DEF-123";
    private static final Duration VALIDITA_ATTIVAZIONE = Duration.ofHours(72);

    // testo dell'email

    @Test
    @DisplayName("Oggetto, link, durata di 15 minuti e indirizzo dell'account, in testo e in HTML")
    void contenutoDellEmail() {
        Contenuto email = ModelloEmailUtenze.recuperoPassword("mario.rossi@picus.test", LINK, RecuperoPasswordService.DURATA_VALIDITA);

        assertThat(email.oggetto()).isEqualTo("Nuova password per PICUS");
        assertThat(List.of(email.testo(), email.html())).as("testo e HTML: link, durata, indirizzo e avviso")
                .allSatisfy(corpo -> assertThat(corpo).contains(LINK,
                        "Il link vale 15 minuti e una sola volta.",
                        "mario.rossi@picus.test",
                        "Non l’hai chiesto tu? Ignora questa email: la password resta quella di adesso."));
        assertThat(email.testo()).startsWith("Hai chiesto di cambiare la password del tuo account PICUS.\n\n")
                .contains("Scegli la nuova password:\n" + LINK);
        assertThat(email.html()).contains(">Scegli una nuova password</h1>", "href=\"" + LINK + "\"");
    }

    @Test
    @DisplayName("Indirizzo e link sono resi sicuri per l'HTML")
    void htmlSicuro() {
        String link = "https://picus.test/recupera#token=a&x=\"b\"";
        Contenuto email = ModelloEmailUtenze.recuperoPassword("<script>alert(1)</script>", link, RecuperoPasswordService.DURATA_VALIDITA);

        assertThat(email.html())
                .contains("&lt;script&gt;alert(1)&lt;/script&gt;", "token=a&amp;x=&quot;b&quot;")
                .doesNotContain("<script>");
    }

    // spedizione con l'adattatore SMTP

    @Test
    @DisplayName("L'adattatore spedisce all'indirizzo dell'account il link a /recupera con il token codificato")
    void spedizioneSmtp() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test/", "noreply@picus.test", "PICUS"), VALIDITA_ATTIVAZIONE);

        adattatore.inviaLinkResetPassword("utente@picus.test", "Mario", "a+b/c=");

        assertThat(posta.trattenute).hasSize(1);
        MimeMessage messaggio = posta.trattenute.get(0);
        assertThat(messaggio.getAllRecipients()).containsExactly(new InternetAddress("utente@picus.test"));
        assertThat(((InternetAddress) messaggio.getFrom()[0]).getAddress()).isEqualTo("noreply@picus.test");
        assertThat(messaggio.getSubject()).isEqualTo("Nuova password per PICUS");
        // una sola barra dopo l'host, token nel frammento (non arriva al server) e codificato per l'indirizzo
        assertThat(testoDi(messaggio))
                .contains("https://picus.test/recupera#token=a%2Bb%2Fc%3D", "15 minuti", "utente@picus.test")
                .doesNotContain("?token=", "token=a+b/c=");
    }

    @Test
    @DisplayName("Anche il link di attivazione porta il token nel frammento dell'URL, mai nella query string")
    void linkDiAttivazioneNelFrammento() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"), VALIDITA_ATTIVAZIONE);

        adattatore.inviaLinkAttivazione("utente@picus.test", "Mario", "a+b/c=");

        assertThat(posta.trattenute).hasSize(1);
        assertThat(testoDi(posta.trattenute.get(0)))
                .contains("https://picus.test/attiva#token=a%2Bb%2Fc%3D")
                .doesNotContain("?token=");
    }

    @Test
    @DisplayName("Se il server rifiuta, l'adattatore segnala l'errore senza riportare indirizzo o token")
    void spedizioneFallita() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.guasta = true;
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"), VALIDITA_ATTIVAZIONE);

        assertThatThrownBy(() -> adattatore.inviaLinkResetPassword("utente@picus.test", "Mario", "token-segreto"))
                .isInstanceOf(IllegalStateException.class)
                .message().doesNotContain("token-segreto", "utente@picus.test");
    }

    /** Raccoglie il testo di tutte le parti del messaggio, in chiaro e HTML. */
    private static String testoDi(Part parte) throws Exception {
        // Il messaggio non è stato spedito davvero, quindi le intestazioni non sono aggiornate: si guarda il contenuto.
        Object contenuto = parte.getContent();
        if (contenuto instanceof String testoSemplice) {
            return testoSemplice;
        }
        StringBuilder testo = new StringBuilder();
        if (contenuto instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                testo.append(testoDi(multipart.getBodyPart(i))).append('\n');
            }
        }
        return testo.toString();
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
