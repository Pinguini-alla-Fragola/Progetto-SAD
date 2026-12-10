package it.unina.picus.comunicazioni.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.EsitoSpedizione;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/*
Spedizione SMTP dell'avviso di una comunicazione: il messaggio vero, trattenuto invece di partire, va all'indirizzo
del recapito, ha l'oggetto del suo genere e motivo, il link diretto alla pagina della comunicazione e il logo allegato.
*/
@Tag("unit")
@DisplayName("Spedizione SMTP degli avvisi delle comunicazioni")
class PostaAvvisiSmtpTest {

    private static final UUID COMUNICAZIONE = UUID.fromString("3f2a9c1e-0000-4000-8000-000000000001");
    private static final Recapito RECAPITO = new Recapito("segreteria@parrocchia.it", "Parrocchia San Gennaro");

    @Test
    @DisplayName("Il messaggio va al recapito, con l'oggetto del genere e il link alla pagina della comunicazione")
    void messaggio() throws MessagingException, IOException {
        PostaTrattenuta posta = new PostaTrattenuta();
        PostaAvvisiSmtp adattatore = new PostaAvvisiSmtp(posta, "https://picus.test//", "noreply@picus.test", "PICUS");

        EsitoSpedizione esito = adattatore.spedisci(RECAPITO, avviso(GenereComunicazione.PROMEMORIA,
                MotivoAvvisoEmail.INVIO));

        assertThat(esito).isEqualTo(EsitoSpedizione.INVIATA);
        assertThat(posta.trattenute).hasSize(1);
        MimeMessage messaggio = posta.trattenute.getFirst();
        assertThat(messaggio.getAllRecipients()).extracting(indirizzo -> ((InternetAddress) indirizzo).getAddress())
                .containsExactly("segreteria@parrocchia.it");
        assertThat(messaggio.getSubject()).isEqualTo("Nuovo promemoria dal Banco");
        List<Part> parti = new ArrayList<>();
        raccogli(messaggio, parti);
        String testo = parti.stream().map(PostaAvvisiSmtpTest::testo).reduce("", String::concat);
        assertThat(testo).contains("https://picus.test/comunicazioni/" + COMUNICAZIONE + "\n")
                .as("niente più link alla scrivania").doesNotContain("#comunicazioni");
        assertThat(parti).as("logo allegato").extracting(parte -> intestazione(parte, "Content-ID"))
                .contains("<picus-logo>");
    }

    @Test
    @DisplayName("Il sollecito ha il suo oggetto")
    void sollecito() throws MessagingException {
        PostaTrattenuta posta = new PostaTrattenuta();
        PostaAvvisiSmtp adattatore = new PostaAvvisiSmtp(posta, "https://picus.test", "noreply@picus.test", "PICUS");

        adattatore.spedisci(RECAPITO, avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.SOLLECITO));

        assertThat(posta.trattenute.getFirst().getSubject())
                .isEqualTo("Da leggere: comunicazione del Banco del 3 dicembre");
    }

    @Test
    @DisplayName("Se il server rifiuta, l'esito è non riuscita e non parte nulla")
    void serverGuasto() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.guasta = true;
        PostaAvvisiSmtp adattatore = new PostaAvvisiSmtp(posta, "https://picus.test", "noreply@picus.test", "PICUS");

        EsitoSpedizione esito = adattatore.spedisci(RECAPITO,
                avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO));

        assertThat(esito).isEqualTo(EsitoSpedizione.NON_RIUSCITA);
        assertThat(posta.trattenute).isEmpty();
    }

    private static AvvisoPrenotato avviso(GenereComunicazione genere, MotivoAvvisoEmail motivo) {
        return new AvvisoPrenotato(UUID.randomUUID(), COMUNICAZIONE, UUID.randomUUID(), 1, genere,
                Instant.parse("2026-12-03T09:30:00Z"), motivo);
    }

    private static void raccogli(Part parte, List<Part> parti) throws MessagingException, IOException {
        parti.add(parte);
        if (parte.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart figlia = multipart.getBodyPart(i);
                raccogli(figlia, parti);
            }
        }
    }

    /** Il testo della parte, vuoto se non è testuale; un messaggio illeggibile fa fallire il test. */
    private static String testo(Part parte) {
        try {
            return parte.getContent() instanceof String testo ? testo : "";
        } catch (MessagingException | IOException illeggibile) {
            throw new IllegalStateException("Parte del messaggio illeggibile", illeggibile);
        }
    }

    private static String intestazione(Part parte, String nome) {
        try {
            String[] valori = parte.getHeader(nome);
            return valori == null ? null : valori[0];
        } catch (MessagingException illeggibile) {
            throw new IllegalStateException("Intestazione illeggibile: " + nome, illeggibile);
        }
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
