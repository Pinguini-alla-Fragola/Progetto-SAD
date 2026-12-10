package it.unina.picus.comunicazioni.interno.integrazioni;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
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
@DisplayName("Spedizione SMTP degli avvisi delle comunicazioni")
class PostaAvvisiSmtpTest {

    private static final UUID COMUNICAZIONE = UUID.fromString("3f2a9c1e-0000-4000-8000-000000000001");
    private static final Recapito RECAPITO = new Recapito("segreteria@parrocchia.it", "Parrocchia San Gennaro");

    @Test
    @DisplayName("Il messaggio va al recapito, con l'oggetto del genere e il link alla pagina della comunicazione")
    void messaggio() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        PostaAvvisiSmtp adattatore = new PostaAvvisiSmtp(new SpedizioneEmail(posta, "https://picus.test//", "noreply@picus.test", "PICUS"));

        EsitoSpedizione esito = uno(adattatore, avviso(GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.INVIO));

        assertEquals(EsitoSpedizione.INVIATA, esito);
        MimeMessage messaggio = posta.trattenute.get(0);
        assertEquals("segreteria@parrocchia.it", ((InternetAddress) messaggio.getAllRecipients()[0]).getAddress());
        assertEquals("Nuovo promemoria dal Banco", messaggio.getSubject());
        List<Part> parti = new ArrayList<>();
        raccogli(messaggio, parti);
        String testo = parti.stream().map(PostaAvvisiSmtpTest::testo).reduce("", String::concat);
        assertTrue(testo.contains("https://picus.test/comunicazioni/" + COMUNICAZIONE + "\n"), testo);
        assertFalse(testo.contains("#comunicazioni"), "niente più link alla scrivania");
        assertTrue(parti.stream().anyMatch(p -> "<picus-logo>".equals(intestazione(p, "Content-ID"))), "logo");
    }

    @Test
    @DisplayName("Il sollecito ha il suo oggetto")
    void sollecito() throws Exception {
        PostaTrattenuta posta = new PostaTrattenuta();
        PostaAvvisiSmtp adattatore = new PostaAvvisiSmtp(new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"));

        uno(adattatore, avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.SOLLECITO));

        assertEquals("Da leggere: comunicazione del Banco del 3 dicembre", posta.trattenute.get(0).getSubject());
    }

    @Test
    @DisplayName("Se il server rifiuta, l'esito è non riuscita e non parte nulla")
    void serverGuasto() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.guasta = true;
        PostaAvvisiSmtp adattatore = new PostaAvvisiSmtp(new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"));

        assertEquals(EsitoSpedizione.NON_RIUSCITA,
                uno(adattatore, avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO)));
        assertTrue(posta.trattenute.isEmpty());
    }

    @Test
    @DisplayName("Un lotto parte su una sola connessione e il rifiuto di un indirizzo non tocca gli altri")
    void lotto() {
        PostaTrattenuta posta = new PostaTrattenuta();
        posta.rifiutato = "guasto@picus.test";
        PostaAvvisiSmtp adattatore = new PostaAvvisiSmtp(new SpedizioneEmail(posta, "https://picus.test", "noreply@picus.test", "PICUS"));
        AvvisoPrenotato avviso = avviso(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO);

        List<EsitoSpedizione> esiti = adattatore.spedisci(List.of(new Spedizione(RECAPITO, avviso),
                new Spedizione(new Recapito("guasto@picus.test", "Guasto"), avviso),
                new Spedizione(new Recapito("caritas@picus.test", "Caritas"), avviso)));

        assertEquals(List.of(EsitoSpedizione.INVIATA, EsitoSpedizione.NON_RIUSCITA, EsitoSpedizione.INVIATA), esiti);
        assertEquals(1, posta.connessioni);
        assertEquals(2, posta.trattenute.size());
    }

    private static EsitoSpedizione uno(PostaAvvisiSmtp adattatore, AvvisoPrenotato avviso) {
        List<EsitoSpedizione> esiti = adattatore.spedisci(List.of(new Spedizione(RECAPITO, avviso)));
        assertEquals(1, esiti.size());
        return esiti.get(0);
    }

    private static AvvisoPrenotato avviso(GenereComunicazione genere, MotivoAvvisoEmail motivo) {
        return new AvvisoPrenotato(UUID.randomUUID(), COMUNICAZIONE, UUID.randomUUID(), 1, genere,
                Instant.parse("2026-12-03T09:30:00Z"), motivo);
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

    private static String testo(Part parte) {
        try {
            return parte.getContent() instanceof String testo ? testo : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String intestazione(Part parte, String nome) {
        try {
            String[] valori = parte.getHeader(nome);
            return valori == null ? null : valori[0];
        } catch (Exception e) {
            return null;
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
