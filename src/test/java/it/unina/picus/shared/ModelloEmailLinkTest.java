package it.unina.picus.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.ModelloEmailLink.Dato;
import it.unina.picus.shared.ModelloEmailLink.Introduzione;
import it.unina.picus.shared.ModelloEmailLink.Testi;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;

/*
Impaginazione comune delle email di PICUS: un solo modello costruisce oggetto, HTML e testo semplice. L'HTML porta il
logo allegato, le regole per il telefono e per il tema scuro e una riga d'anteprima; il testo semplice ripete le stesse
frasi senza il titolo, che è già nell'oggetto.
*/
@DisplayName("Impaginazione comune delle email")
class ModelloEmailLinkTest {

    private static final String LINK = "https://picus.test/attiva#token=abc";

    private static final Testi TESTI = new Testi("Attiva il tuo account PICUS",
            "Scegli la password per entrare la prima volta.", "Attiva il tuo account", "Scegli la password",
            List.of("Il link vale 72 ore e una sola volta.", "Non aspettavi questa email? Puoi ignorarla."));

    private static Contenuto esempio() {
        return ModelloEmailLink.componi(TESTI, new Introduzione("L’account PICUS di ", "Parrocchia San Gennaro",
                " è pronto."), List.of(new Dato("Email dell’account", "segreteria@parrocchia.it")), LINK);
    }

    @Test
    @DisplayName("L'HTML ha il logo allegato, la riga d'anteprima, il titolo e il pulsante verso il link")
    void htmlConLogoAnteprimaEPulsante() {
        Contenuto email = esempio();

        assertEquals("Attiva il tuo account PICUS", email.oggetto());
        assertTrue(email.html().contains("src=\"cid:picus-logo\""), "logo assente");
        assertTrue(email.html().contains("Scegli la password per entrare la prima volta."), "anteprima assente");
        assertTrue(email.html().contains(">Attiva il tuo account</h1>"), "titolo assente");
        assertTrue(email.html().contains("href=\"" + LINK + "\""), "link assente");
        assertTrue(email.html().contains(">Scegli la password</a>"), "pulsante assente");
        assertTrue(email.html().contains("<strong"), "nome non in evidenza");
        assertTrue(email.html().contains("Parrocchia San Gennaro</strong> è pronto."));
        assertTrue(email.html().contains("Email dell’account"));
        assertTrue(email.html().contains("segreteria@parrocchia.it"));
        assertTrue(email.html().contains("Email automatica di PICUS. Le risposte a questo indirizzo non vengono lette."));
        assertFalse(email.html().contains("Note importanti"), "il riquadro giallo non c'è più");
    }

    @Test
    @DisplayName("L'HTML dichiara il tema scuro e ha le regole per il telefono e per il tema scuro")
    void htmlConTemaScuroETelefono() {
        String html = esempio().html();

        assertTrue(html.contains("<meta name=\"color-scheme\" content=\"light dark\">"));
        assertTrue(html.contains("@media only screen and (max-width: 480px)"));
        assertTrue(html.contains("@media (prefers-color-scheme: dark)"));
        // colori di PICUS: carta chiara e blu ardesia, e nel tema scuro il blu chiaro dell'app
        assertTrue(html.contains("#253f4c"));
        assertTrue(html.contains("#f5f3ed"));
        assertTrue(html.contains("#8ccbe0"));
    }

    @Test
    @DisplayName("Nome, dati e link scritti da persone sono resi sicuri per l'HTML")
    void valoriResiSicuri() {
        String link = "https://picus.test/attiva#token=a&x=\"b\"";
        Contenuto email = ModelloEmailLink.componi(TESTI, new Introduzione("L’account di ", "<script>x</script>",
                " è pronto."), List.of(new Dato("Email", "a&b@picus.test")), link);

        assertFalse(email.html().contains("<script>"));
        assertTrue(email.html().contains("&lt;script&gt;x&lt;/script&gt;"));
        assertTrue(email.html().contains("a&amp;b@picus.test"));
        assertTrue(email.html().contains("token=a&amp;x=&quot;b&quot;"));
        assertFalse(email.html().contains("x=\"b\""));
    }

    @Test
    @DisplayName("Il testo semplice parte dalla frase, senza titolo, e ha link, dati, note e piede")
    void testoSemplice() {
        String testo = esempio().testo();

        assertTrue(testo.startsWith("L’account PICUS di Parrocchia San Gennaro è pronto.\n\n"), testo);
        assertFalse(testo.contains("Attiva il tuo account\n"), "il titolo ripete l'oggetto");
        assertTrue(testo.contains("Scegli la password:\n" + LINK + "\n"), testo);
        assertTrue(testo.contains("Email dell’account: segreteria@parrocchia.it\n"), testo);
        assertTrue(testo.contains("Il link vale 72 ore e una sola volta.\n"), testo);
        assertTrue(testo.contains("Non aspettavi questa email? Puoi ignorarla.\n"), testo);
        assertTrue(testo.endsWith("Email automatica di PICUS. Le risposte a questo indirizzo non vengono lette.\n"));
    }

    @Test
    @DisplayName("Un'introduzione senza parte in evidenza si scrive com'è")
    void introduzioneSemplice() {
        Contenuto email = ModelloEmailLink.componi(TESTI, Introduzione.semplice("Il tuo account PICUS è pronto."),
                List.of(), LINK);

        assertTrue(email.testo().startsWith("Il tuo account PICUS è pronto.\n\n"));
        assertFalse(email.html().contains("<strong"));
        assertFalse(email.testo().contains(": \n"), "nessun dato vuoto");
    }

    @Test
    @DisplayName("Il messaggio ha oggetto, testo, HTML e il logo PNG allegato con il suo Content-ID")
    void messaggioConLogoAllegato() throws Exception {
        MimeMessage messaggio = new JavaMailSenderImpl().createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(messaggio, true, "UTF-8");

        ModelloEmailLink.scrivi(helper, esempio());
        messaggio.saveChanges();

        assertEquals("Attiva il tuo account PICUS", messaggio.getSubject());
        List<Part> parti = new ArrayList<>();
        raccogli(messaggio, parti);
        Part logo = parti.stream().filter(p -> "<picus-logo>".equals(contentId(p))).findFirst().orElse(null);
        assertNotNull(logo, "logo non allegato");
        assertTrue(logo.getContentType().startsWith("image/png"), logo.getContentType());
        byte[] png = logo.getInputStream().readAllBytes();
        assertTrue(png.length > 8 && png[1] == 'P' && png[2] == 'N' && png[3] == 'G', "non è un PNG");
        assertTrue(parti.stream().anyMatch(p -> tipo(p).startsWith("text/plain")));
        assertTrue(parti.stream().anyMatch(p -> tipo(p).startsWith("text/html")));
    }

    private static void raccogli(Part parte, List<Part> parti) throws Exception {
        parti.add(parte);
        if (parte.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart figlia = multipart.getBodyPart(i);
                raccogli(figlia, parti);
            }
        }
    }

    private static String contentId(Part parte) {
        try {
            String[] valori = parte.getHeader("Content-ID");
            return valori == null ? null : valori[0];
        } catch (Exception e) {
            return null;
        }
    }

    private static String tipo(Part parte) {
        try {
            return parte.getContentType();
        } catch (Exception e) {
            return "";
        }
    }
}
