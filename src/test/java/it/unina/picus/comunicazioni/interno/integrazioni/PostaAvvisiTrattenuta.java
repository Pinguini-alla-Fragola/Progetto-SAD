package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.springframework.mail.javamail.JavaMailSenderImpl;

import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.shared.SpedizioneEmail;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/**
 * Spedizione SMTP vera degli avvisi, con i messaggi trattenuti in memoria invece di partire: ai test della consegna,
 * che stanno in un altro pacchetto, fa leggere l'indirizzo e la parte HTML davvero spediti. Prima di ogni lotto esegue
 * l'azione data, per simulare quello che succede mentre la consegna spedisce.
 */
public final class PostaAvvisiTrattenuta implements PostaAvvisi {

    private final List<MimeMessage> trattenuti = new CopyOnWriteArrayList<>();
    private final Consumer<List<Spedizione>> durante;
    private final PostaAvvisiSmtp smtp;

    /** @param durante azione eseguita prima di ogni lotto, con le spedizioni del lotto */
    public PostaAvvisiTrattenuta(Consumer<List<Spedizione>> durante) {
        this.durante = durante;
        this.smtp = new PostaAvvisiSmtp(new SpedizioneEmail(new JavaMailSenderImpl() {
            /** Come il trasporto vero, fissa le intestazioni di ogni parte prima di spedire. */
            @Override
            protected void doSend(MimeMessage[] messaggi, Object[] originali) {
                for (MimeMessage messaggio : messaggi) {
                    try {
                        messaggio.saveChanges();
                    } catch (MessagingException illeggibile) {
                        throw new IllegalStateException("Messaggio non completabile", illeggibile);
                    }
                    trattenuti.add(messaggio);
                }
            }
        }, "https://picus.test", "noreply@picus.test", "PICUS"));
    }

    @Override
    public List<EsitoSpedizione> spedisci(List<Spedizione> spedizioni) {
        durante.accept(spedizioni);
        return smtp.spedisci(spedizioni);
    }

    /** {@return gli indirizzi dei messaggi trattenuti, nell'ordine di spedizione} */
    public List<String> indirizzi() {
        return trattenuti.stream().map(PostaAvvisiTrattenuta::indirizzo).toList();
    }

    /**
     * @param posizione posizione del messaggio nell'ordine di spedizione
     * @return la parte HTML del messaggio
     */
    public String html(int posizione) {
        try {
            return html(trattenuti.get(posizione));
        } catch (MessagingException | IOException illeggibile) {
            throw new IllegalStateException("Messaggio trattenuto illeggibile", illeggibile);
        }
    }

    private static String html(Part parte) throws MessagingException, IOException {
        if (parte.isMimeType("text/html")) {
            return (String) parte.getContent();
        }
        if (parte.getContent() instanceof Multipart multipart) {
            StringBuilder testo = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                testo.append(html(multipart.getBodyPart(i)));
            }
            return testo.toString();
        }
        return "";
    }

    private static String indirizzo(MimeMessage messaggio) {
        try {
            return ((InternetAddress) messaggio.getAllRecipients()[0]).getAddress();
        } catch (MessagingException illeggibile) {
            throw new IllegalStateException("Destinatario illeggibile", illeggibile);
        }
    }
}
