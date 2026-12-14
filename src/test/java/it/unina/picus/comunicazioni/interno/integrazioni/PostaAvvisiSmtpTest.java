package it.unina.picus.comunicazioni.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.Spedizione;
import it.unina.picus.shared.SpedizioneEmail;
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
    private static final String CODICE = "0123456789abcdef".repeat(4);
    private static final Recapito RECAPITO = new Recapito("segreteria@parrocchia.it", "Parrocchia San Gennaro");

    @Test
    @DisplayName("Il messaggio va al recapito, con l'oggetto del genere e il link alla pagina della comunicazione")
    void messaggio() throws MessagingException, IOException {
        PostaTrattenuta posta = new PostaTrattenuta();
        PostaAvvisiSmtp adattatore = adattatore(posta, "https://picus.test//");

        EsitoSpedizione esito = uno(adattatore, avviso(GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.INVIO));

        assertThat(esito).isEqualTo(EsitoSpedizione.INVIATA);
        assertThat(posta.trattenute).hasSize(1);
        MimeMessage messaggio = posta.trattenute.getFirst();
        assertThat(messaggio.getAllRecipients()).extracting(indirizzo -> ((InternetAddress) indirizzo).getAddress())
                .containsExactly("segreteria@parrocchia.it");
        assertThat(messaggio.getSubject()).isEqualTo("Nuovo promemoria dal Banco");
        List<Part> parti = new ArrayList<>();
        raccogli(messaggio, parti);
        String testo = parti.stream().map(PostaAvvisiSmtpTest::testo).reduce("", String::concat);
        assertThat(testo).contains("https://picus.test/comunicazioni/" + COMUNICAZIONE + "?da-email=" + CODICE + "\n")
                .as("niente più link alla scrivania").doesNotContain("#comunicazioni");
        assertThat(testo).as("nessuna immagine invisibile né indirizzo sotto il pulsante")
                .doesNotContain("/email/aperture/", "copia questo indirizzo");
        assertThat(parti).as("logo allegato").extracting(parte -> intestazione(parte, "Content-ID"))
                .contains("<picus-logo>");
    }

    @Test
    @DisplayName("Il sollecito ha il suo oggetto")
    void sollecito() throws MessagingException {
        PostaTrattenuta posta = new PostaTrattenuta();
        PostaAvvisiSmtp adattatore = adattatore(posta, "https://picus.test");

        uno(adattatore, avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.SOLLECITO));

        assertThat(posta.trattenute.getFirst().getSubject())
                .isEqualTo("Da leggere: comunicazione del Banco del 3 dicembre");
    }

    @Test
    @DisplayName("Se il server rifiuta, l'esito è non riuscita e non parte nulla")
    void serverGuasto() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.guasta = true;
        PostaAvvisiSmtp adattatore = adattatore(posta, "https://picus.test");

        EsitoSpedizione esito = uno(adattatore, avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO));

        assertThat(esito).isEqualTo(EsitoSpedizione.NON_RIUSCITA);
        assertThat(posta.trattenute).isEmpty();
    }

    @Test
    @DisplayName("Un lotto parte su una sola connessione e il rifiuto di un indirizzo non tocca gli altri")
    void lotto() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.rifiutato = "guasto@picus.test";
        PostaAvvisiSmtp adattatore = adattatore(posta, "https://picus.test");
        AvvisoPrenotato avviso = avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO);

        List<EsitoSpedizione> esiti = adattatore.spedisci(List.of(new Spedizione(RECAPITO, avviso),
                new Spedizione(new Recapito("guasto@picus.test", "Guasto"), avviso),
                new Spedizione(new Recapito("caritas@picus.test", "Caritas"), avviso)));

        assertThat(esiti).containsExactly(EsitoSpedizione.INVIATA, EsitoSpedizione.NON_RIUSCITA,
                EsitoSpedizione.INVIATA);
        assertThat(posta.connessioni).isEqualTo(1);
        assertThat(posta.trattenute).hasSize(2);
    }

    private static PostaAvvisiSmtp adattatore(PostaTrattenuta posta, String indirizzoBase) {
        return new PostaAvvisiSmtp(new SpedizioneEmail(posta, indirizzoBase, "noreply@picus.test", "PICUS"));
    }

    /** Spedisce un lotto di un solo avviso al recapito e ne restituisce l'unico esito. */
    private static EsitoSpedizione uno(PostaAvvisiSmtp adattatore, AvvisoPrenotato avviso) {
        List<EsitoSpedizione> esiti = adattatore.spedisci(List.of(new Spedizione(RECAPITO, avviso)));
        assertThat(esiti).hasSize(1);
        return esiti.getFirst();
    }

    private static AvvisoPrenotato avviso(GenereComunicazione genere, MotivoAvvisoEmail motivo) {
        return new AvvisoPrenotato(UUID.randomUUID(), COMUNICAZIONE, UUID.randomUUID(), 1, genere,
                Instant.parse("2026-12-03T09:30:00Z"), motivo, CODICE);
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

    /**
     * Server di posta finto: costruisce i messaggi veri ma li trattiene, oppure li rifiuta se guasto. Come il server
     * vero, rifiuta un indirizzo alla volta e dice quali messaggi non sono partiti.
     */
    private static final class PostaTrattenuta extends JavaMailSenderImpl {
        final List<MimeMessage> trattenute = new ArrayList<>();
        boolean guasta;
        String rifiutato;
        int connessioni;

        @Override
        protected void doSend(MimeMessage[] messaggi, Object[] originali) {
            if (guasta) {
                throw new MailSendException("connessione rifiutata");
            }
            connessioni++;
            Map<Object, Exception> rifiutati = new LinkedHashMap<>();
            for (MimeMessage messaggio : messaggi) {
                if (destinatario(messaggio).equals(rifiutato)) {
                    rifiutati.put(messaggio, new MessagingException("indirizzo rifiutato"));
                } else {
                    trattenute.add(messaggio);
                }
            }
            if (!rifiutati.isEmpty()) {
                throw new MailSendException(rifiutati);
            }
        }

        private static String destinatario(MimeMessage messaggio) {
            try {
                return ((InternetAddress) messaggio.getAllRecipients()[0]).getAddress();
            } catch (MessagingException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
