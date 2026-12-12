package it.unina.picus.shared;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/**
 * Infrastruttura comune delle email di PICUS: mittente, indirizzo pubblico dell'applicazione per i link, messaggio
 * multipart UTF-8 scritto con {@link ModelloEmailLink} e spedizione. Gli adattatori dei moduli scelgono il testo e
 * traducono l'esito; qui c'è l'unico punto che parla con il server di posta.
 */
public class SpedizioneEmail {

    private final JavaMailSender mailSender;
    private final String base;
    private final String mittente;
    private final String nomeMittente;

    /**
     * Crea la spedizione con i valori della configurazione ({@link ConfigurazioneSpedizioneEmail}).
     *
     * @param mailSender client SMTP
     * @param baseUrl indirizzo pubblico dell'applicazione, base dei link; spazi e barre finali non contano
     * @param mittente indirizzo del mittente
     * @param nomeMittente nome mostrato del mittente
     */
    public SpedizioneEmail(JavaMailSender mailSender, String baseUrl, String mittente, String nomeMittente) {
        this.mailSender = mailSender;
        this.base = senzaBarraFinale(baseUrl);
        this.mittente = mittente;
        this.nomeMittente = nomeMittente;
    }

    /**
     * Indirizzo completo di una pagina di PICUS.
     *
     * @param percorso percorso della pagina, con la barra iniziale
     * @return indirizzo pubblico della pagina
     */
    public String link(String percorso) {
        return base + percorso;
    }

    /**
     * Prepara il messaggio per un destinatario, senza spedirlo.
     *
     * @param destinatario indirizzo del destinatario
     * @param contenuto email composta con {@link ModelloEmailLink#componi}
     * @return il messaggio da spedire
     * @throws MessagingException se il messaggio non accetta le parti o l'indirizzo
     * @throws UnsupportedEncodingException se il nome del mittente non si codifica
     */
    public MimeMessage messaggio(String destinatario, Contenuto contenuto)
            throws MessagingException, UnsupportedEncodingException {
        MimeMessage messaggio = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(messaggio, true, StandardCharsets.UTF_8.name());
        helper.setFrom(mittente, nomeMittente);
        helper.setTo(destinatario);
        ModelloEmailLink.scrivi(helper, contenuto);
        return messaggio;
    }

    /**
     * Spedisce i messaggi su una sola connessione al server di posta. Se qualcuno non parte, l'eccezione
     * ({@link org.springframework.mail.MailSendException#getFailedMessages()}) dice quali.
     *
     * @param messaggi messaggi preparati con {@link #messaggio}
     * @throws MailException se il server rifiuta qualche messaggio o non risponde
     */
    public void spedisci(MimeMessage... messaggi) {
        mailSender.send(messaggi);
    }

    private static String senzaBarraFinale(String baseUrl) {
        String pulito = baseUrl.strip();
        while (pulito.endsWith("/")) {
            pulito = pulito.substring(0, pulito.length() - 1);
        }
        return pulito;
    }
}
