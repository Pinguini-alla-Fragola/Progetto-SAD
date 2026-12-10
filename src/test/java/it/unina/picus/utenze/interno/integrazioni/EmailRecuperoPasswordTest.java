package it.unina.picus.utenze.interno.integrazioni;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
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
@DisplayName("Email con il link di recupero password")
class EmailRecuperoPasswordTest {

    private static final String LINK = "https://picus.test/recupera#token=abc_DEF-123";

    // testo dell'email

    @Test
    @DisplayName("Oggetto, link, durata di 15 minuti e indirizzo dell'account, in testo e in HTML")
    void contenutoDellEmail() {
        Contenuto email = ModelloEmailUtenze.recuperoPassword("mario.rossi@picus.test", LINK, RecuperoPasswordService.DURATA_VALIDITA);

        assertEquals("Nuova password per PICUS", email.oggetto());
        for (String corpo : List.of(email.testo(), email.html())) {
            assertTrue(corpo.contains(LINK), "link assente");
            assertTrue(corpo.contains("Il link vale 15 minuti e una sola volta."), "durata assente");
            assertTrue(corpo.contains("mario.rossi@picus.test"), "indirizzo assente");
            assertTrue(corpo.contains("Non l’hai chiesto tu? Ignora questa email: la password resta quella di adesso."));
        }
        assertTrue(email.testo().startsWith("Hai chiesto di cambiare la password del tuo account PICUS.\n\n"));
        assertTrue(email.testo().contains("Scegli la nuova password:\n" + LINK));
        assertTrue(email.html().contains(">Scegli una nuova password</h1>"));
        assertTrue(email.html().contains("href=\"" + LINK + "\""));
    }

    @Test
    @DisplayName("Indirizzo e link sono resi sicuri per l'HTML")
    void htmlSicuro() {
        String link = "https://picus.test/recupera#token=a&x=\"b\"";
        Contenuto email = ModelloEmailUtenze.recuperoPassword("<script>alert(1)</script>", link, RecuperoPasswordService.DURATA_VALIDITA);

        assertFalse(email.html().contains("<script>"));
        assertTrue(email.html().contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(email.html().contains("token=a&amp;x=&quot;b&quot;"));
    }

    // spedizione con l'adattatore SMTP

    @Test
    @DisplayName("L'adattatore spedisce all'indirizzo dell'account il link a /recupera con il token codificato")
    void spedizioneSmtp() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        InvioEmailSmtp adattatore =
                new InvioEmailSmtp(new SpedizioneEmail(posta, "https://picus.test/", "noreply@picus.test", "PICUS"), Duration.ofHours(72));

        adattatore.inviaLinkResetPassword("utente@picus.test", "Mario", "a+b/c=");

        assertEquals(1, posta.trattenute.size());
        MimeMessage messaggio = posta.trattenute.get(0);
        assertArrayEquals(new Address[] {new InternetAddress("utente@picus.test")}, messaggio.getAllRecipients());
        assertEquals("noreply@picus.test", ((InternetAddress) messaggio.getFrom()[0]).getAddress());
        assertEquals("Nuova password per PICUS", messaggio.getSubject());
        String corpo = testoDi(messaggio);
        // una sola barra dopo l'host, token nel frammento (non arriva al server) e codificato per l'indirizzo
        assertTrue(corpo.contains("https://picus.test/recupera#token=a%2Bb%2Fc%3D"), corpo);
        assertFalse(corpo.contains("?token="), corpo);
        assertFalse(corpo.contains("token=a+b/c="));
        assertTrue(corpo.contains("15 minuti"));
        assertTrue(corpo.contains("utente@picus.test"), "indirizzo dell'account assente");
    }

    @Test
    @DisplayName("Anche il link di attivazione porta il token nel frammento dell'URL, mai nella query string")
    void linkDiAttivazioneNelFrammento() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        InvioEmailSmtp adattatore =
                new InvioEmailSmtp(new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"), Duration.ofHours(72));

        adattatore.inviaLinkAttivazione("utente@picus.test", "Mario", "a+b/c=");

        String corpo = testoDi(posta.trattenute.get(0));
        assertTrue(corpo.contains("https://picus.test/attiva#token=a%2Bb%2Fc%3D"), corpo);
        assertFalse(corpo.contains("?token="), corpo);
    }

    @Test
    @DisplayName("Se il server rifiuta, l'adattatore segnala l'errore senza riportare indirizzo o token")
    void spedizioneFallita() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.guasta = true;
        InvioEmailSmtp adattatore =
                new InvioEmailSmtp(new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"), Duration.ofHours(72));

        IllegalStateException errore = assertThrows(IllegalStateException.class,
                () -> adattatore.inviaLinkResetPassword("utente@picus.test", "Mario", "token-segreto"));

        assertFalse(errore.getMessage().contains("token-segreto"));
        assertFalse(errore.getMessage().contains("utente@picus.test"));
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
                BodyPart figlia = multipart.getBodyPart(i);
                testo.append(testoDi(figlia)).append('\n');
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