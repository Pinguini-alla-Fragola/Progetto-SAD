package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.ModelloEmailLink.Dato;
import it.unina.picus.shared.ModelloEmailLink.Introduzione;
import it.unina.picus.shared.ModelloEmailLink.Testi;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;

/*
Impaginazione comune delle email di PICUS: un solo modello costruisce oggetto, HTML e testo semplice. L'HTML porta il
logo allegato, le regole per il telefono e per il tema scuro e una riga d'anteprima; il testo semplice ripete le stesse
frasi senza il titolo, che è già nell'oggetto.
*/
@Tag("unit")
@DisplayName("Impaginazione comune delle email")
class ModelloEmailLinkTest {

    private static final String LINK = "https://picus.test/attiva#token=abc";

    /** Firma di 8 byte con cui inizia ogni file PNG. */
    private static final byte[] FIRMA_PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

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

        assertThat(email.oggetto()).isEqualTo("Attiva il tuo account PICUS");
        assertThat(email.html())
                .as("logo, anteprima, titolo, link, pulsante, nome in evidenza, dati e piede")
                .contains("src=\"cid:picus-logo\"",
                        "Scegli la password per entrare la prima volta.",
                        ">Attiva il tuo account</h1>",
                        "href=\"" + LINK + "\"",
                        ">Scegli la password</a>",
                        "<strong",
                        "Parrocchia San Gennaro</strong> è pronto.",
                        "Email dell’account",
                        "segreteria@parrocchia.it",
                        "Email automatica di PICUS. Le risposte a questo indirizzo non vengono lette.")
                .as("il riquadro giallo non c'è più")
                .doesNotContain("Note importanti");
    }

    @Test
    @DisplayName("L'HTML dichiara il tema scuro e ha le regole per il telefono e per il tema scuro")
    void htmlConTemaScuroETelefono() {
        assertThat(esempio().html()).contains(
                "<meta name=\"color-scheme\" content=\"light dark\">",
                "@media only screen and (max-width: 480px)",
                "@media (prefers-color-scheme: dark)",
                // colori di PICUS: carta chiara e blu ardesia, e nel tema scuro il blu chiaro dell'app
                "#253f4c", "#f5f3ed", "#8ccbe0");
    }

    @Test
    @DisplayName("Nome, dati e link scritti da persone sono resi sicuri per l'HTML")
    void valoriResiSicuri() {
        String link = "https://picus.test/attiva#token=a&x=\"b\"";
        Contenuto email = ModelloEmailLink.componi(TESTI, new Introduzione("L’account di ", "<script>x</script>",
                " è pronto."), List.of(new Dato("Email", "a&b@picus.test")), link);

        assertThat(email.html())
                .contains("&lt;script&gt;x&lt;/script&gt;", "a&amp;b@picus.test", "token=a&amp;x=&quot;b&quot;")
                .doesNotContain("<script>", "x=\"b\"");
    }

    @Test
    @DisplayName("Il testo semplice parte dalla frase, senza titolo, e ha link, dati, note e piede")
    void testoSemplice() {
        assertThat(esempio().testo())
                .startsWith("L’account PICUS di Parrocchia San Gennaro è pronto.\n\n")
                .contains("Scegli la password:\n" + LINK + "\n",
                        "Email dell’account: segreteria@parrocchia.it\n",
                        "Il link vale 72 ore e una sola volta.\n",
                        "Non aspettavi questa email? Puoi ignorarla.\n")
                .endsWith("Email automatica di PICUS. Le risposte a questo indirizzo non vengono lette.\n")
                .as("il titolo ripete l'oggetto")
                .doesNotContain("Attiva il tuo account\n");
    }

    @Test
    @DisplayName("Un'introduzione senza parte in evidenza si scrive com'è")
    void introduzioneSemplice() {
        Contenuto email = ModelloEmailLink.componi(TESTI, Introduzione.semplice("Il tuo account PICUS è pronto."),
                List.of(), LINK);

        assertThat(email.testo()).startsWith("Il tuo account PICUS è pronto.\n\n")
                .as("nessun dato vuoto").doesNotContain(": \n");
        assertThat(email.html()).doesNotContain("<strong");
    }

    @Test
    @DisplayName("Il messaggio ha oggetto, testo, HTML e il logo PNG allegato con il suo Content-ID")
    void messaggioConLogoAllegato() throws Exception {
        MimeMessage messaggio = new JavaMailSenderImpl().createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(messaggio, true, "UTF-8");

        ModelloEmailLink.scrivi(helper, esempio());
        messaggio.saveChanges();

        assertThat(messaggio.getSubject()).isEqualTo("Attiva il tuo account PICUS");
        List<Part> parti = new ArrayList<>();
        raccogli(messaggio, parti);
        assertThat(parti).extracting(Part::getContentType)
                .anySatisfy(tipo -> assertThat(tipo).startsWith("text/plain"))
                .anySatisfy(tipo -> assertThat(tipo).startsWith("text/html"));
        Part logo = parti.stream().filter(p -> "<picus-logo>".equals(contentId(p))).findFirst().orElse(null);
        assertThat(logo).as("logo allegato").isNotNull();
        assertThat(logo.getContentType()).startsWith("image/png");
        assertThat(logo.getInputStream().readAllBytes()).as("firma PNG").hasSizeGreaterThan(FIRMA_PNG.length)
                .startsWith(FIRMA_PNG);
    }

    @Test
    @Tag("issue-322")
    @DisplayName("L'email misurata aggiunge all'HTML l'immagine da 1 pixel e la nota con le preferenze; il testo no")
    void emailMisurata() {
        String immagine = "https://picus.test/email/aperture/" + "A".repeat(43);
        String preferenze = "https://picus.test/account/preferenze-email";
        Contenuto normale = esempio();
        Contenuto misurata = ModelloEmailLink.componiMisurata(TESTI, new Introduzione("L’account PICUS di ",
                "Parrocchia San Gennaro", " è pronto."), List.of(new Dato("Email dell’account",
                "segreteria@parrocchia.it")), LINK, new ModelloEmailLink.Misurazione(immagine, preferenze));

        assertThat(misurata.oggetto()).isEqualTo(normale.oggetto());
        assertThat(misurata.testo()).as("il testo semplice non ha immagini né note").isEqualTo(normale.testo());
        assertThat(misurata.html())
                .contains("<img src=\"" + immagine + "\" width=\"1\" height=\"1\" alt=\"\"",
                        "uguale per tutti i destinatari, che conta in forma anonima",
                        "href=\"" + preferenze + "\"",
                        "border:0;\">\n</body>");
        assertThat(misurata.html().indexOf(immagine)).as("immagine in fondo, dopo la nota")
                .isGreaterThan(misurata.html().indexOf("in forma anonima"));
        assertThat(normale.html()).doesNotContain("width=\"1\"", "in forma anonima", "preferenze");
    }

    /** Aggiunge a {@code parti} la parte e, se è composta, tutte le sue sottoparti. */
    private static void raccogli(Part parte, List<Part> parti) throws Exception {
        parti.add(parte);
        if (parte.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                raccogli(multipart.getBodyPart(i), parti);
            }
        }
    }

    private static String contentId(Part parte) {
        try {
            String[] valori = parte.getHeader("Content-ID");
            return valori == null ? null : valori[0];
        } catch (MessagingException e) {
            throw new IllegalStateException(e);
        }
    }
}
