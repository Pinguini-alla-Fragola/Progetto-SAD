package it.unina.picus.utenze.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.SpedizioneEmail;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;

/*
Email di attivazione dell'account creato dal Banco: testi approvati, nome dell'organizzazione in evidenza (o una frase
neutra se manca) e durata del link presa dalla configurazione, scritta in ore o, se non sono ore intere, in minuti.
*/
@Tag("unit")
@DisplayName("Email con il link di attivazione")
class EmailAttivazioneTest {

    private static final String LINK = "https://picus.test/attiva#token=abc";
    private static final Duration TRE_GIORNI = Duration.ofHours(72);

    @Test
    @DisplayName("Oggetto, nome in evidenza, email dell'account, durata e link")
    void contenutoConNome() {
        Contenuto email = ModelloEmailUtenze.attivazione("Parrocchia San Gennaro", "segreteria@parrocchia.it", LINK,
                TRE_GIORNI);

        assertThat(email.oggetto()).isEqualTo("Attiva il tuo account PICUS");
        assertThat(email.testo())
                .startsWith("L’account PICUS di Parrocchia San Gennaro è pronto. "
                        + "Scegli una password per entrare la prima volta.\n\n")
                .contains("Scegli la password:\n" + LINK + "\n",
                        "Email dell’account: segreteria@parrocchia.it\n",
                        "Il link vale 72 ore e una sola volta. Se è scaduto, aprilo lo stesso: "
                                + "dalla pagina ne chiedi uno nuovo.\n",
                        "Non aspettavi questa email? Puoi ignorarla: senza password l’account non si attiva.\n");
        assertThat(email.html()).contains(">Attiva il tuo account</h1>",
                "Parrocchia San Gennaro</strong> è pronto.",
                // riga d'anteprima
                "Scegli la password per entrare la prima volta. Il link vale 72 ore.");
    }

    @ParameterizedTest(name = "nome «{0}»")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("Senza nome la frase resta neutra")
    void senzaNome(String nome) {
        Contenuto email = ModelloEmailUtenze.attivazione(nome, "a@picus.test", LINK, TRE_GIORNI);

        assertThat(email.testo())
                .startsWith("Il tuo account PICUS è pronto. Scegli una password per entrare la prima volta.\n\n")
                .doesNotContain("null");
        assertThat(email.html()).doesNotContain("<strong");
    }

    @Test
    @DisplayName("Il nome scritto da una persona è reso sicuro per l'HTML")
    void nomeSicuro() {
        Contenuto email = ModelloEmailUtenze.attivazione(" <b>Caritas</b> ", "a@picus.test", LINK, TRE_GIORNI);

        assertThat(email.html()).contains("&lt;b&gt;Caritas&lt;/b&gt;</strong>").doesNotContain("<b>Caritas</b>");
        assertThat(email.testo()).as("il testo semplice resta com'è")
                .startsWith("L’account PICUS di <b>Caritas</b> è pronto.");
    }

    @Test
    @DisplayName("La durata si scrive in ore se sono intere, in minuti se sono interi, altrimenti in secondi "
            + "o come meno di un secondo")
    void durata() {
        assertThat(note(Duration.ofHours(1))).contains("Il link vale 1 ora e una sola volta.");
        assertThat(note(Duration.ofHours(48))).contains("Il link vale 48 ore e una sola volta.");
        assertThat(note(Duration.ofMinutes(90))).contains("Il link vale 90 minuti e una sola volta.");
        assertThat(note(Duration.ofMinutes(1))).contains("Il link vale 1 minuto e una sola volta.");
        assertThat(note(Duration.ofSeconds(45))).contains("Il link vale 45 secondi e una sola volta.");
        assertThat(note(Duration.ofSeconds(90))).contains("Il link vale 90 secondi e una sola volta.");
        assertThat(note(Duration.ofSeconds(1))).contains("Il link vale 1 secondo e una sola volta.");
        assertThat(note(Duration.ofMillis(500))).contains("Il link vale meno di un secondo e una sola volta.");
    }

    @Test
    @DisplayName("L'adattatore SMTP scrive la durata che riceve dalla configurazione")
    void adattatoreConDurata() throws Exception {
        List<MimeMessage> trattenute = new ArrayList<>();
        JavaMailSenderImpl posta = new JavaMailSenderImpl() {
            @Override
            protected void doSend(MimeMessage[] messaggi, Object[] originali) {
                trattenute.addAll(List.of(messaggi));
            }
        };
        InvioEmailSmtp adattatore = new InvioEmailSmtp(
                new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"), Duration.ofMinutes(90));

        adattatore.inviaLinkAttivazione("utente@picus.test", "Caritas Pozzuoli", "tok");

        assertThat(trattenute).hasSize(1);
        MimeMessage messaggio = trattenute.get(0);
        assertThat(messaggio.getSubject()).isEqualTo("Attiva il tuo account PICUS");
        assertThat(testoDi(messaggio))
                .contains("Il link vale 90 minuti e una sola volta.", "L’account PICUS di Caritas Pozzuoli è pronto.");
    }

    private static String note(Duration validita) {
        return ModelloEmailUtenze.attivazione("X", "a@picus.test", LINK, validita).testo();
    }

    /** Raccoglie il testo di tutte le parti del messaggio, in chiaro e HTML. */
    private static String testoDi(Part parte) throws Exception {
        Object contenuto = parte.getContent();
        if (contenuto instanceof String testo) {
            return testo;
        }
        StringBuilder testo = new StringBuilder();
        if (contenuto instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                testo.append(testoDi(multipart.getBodyPart(i))).append('\n');
            }
        }
        return testo.toString();
    }
}
