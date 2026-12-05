package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/**
 * Spedisce via SMTP l'avviso di una nuova comunicazione, con il testo di {@link ModelloEmailAvviso}. Il link porta
 * alla sezione Comunicazioni dell'area di chi lo apre: non contiene identificativi né token, quindi non dice nulla a
 * chi non può accedere. Nei log finiscono solo il tipo di errore, mai l'indirizzo.
 */
final class PostaAvvisiSmtp implements PostaAvvisi {

    private static final Logger LOG = LoggerFactory.getLogger(PostaAvvisiSmtp.class);

    /** La pagina {@code /dashboard} apre l'area del ruolo di chi accede; l'ancora sceglie la sezione. */
    private static final String PERCORSO_COMUNICAZIONI = "/dashboard#comunicazioni";

    private final JavaMailSender mailSender;
    private final String link;
    private final String mittente;
    private final String nomeMittente;

    /**
     * Crea l'adattatore con i valori della configurazione ({@link ConfigurazionePostaAvvisi}).
     *
     * @param mailSender client SMTP
     * @param baseUrl indirizzo pubblico dell'applicazione, base del link
     * @param mittente indirizzo del mittente
     * @param nomeMittente nome mostrato del mittente
     */
    PostaAvvisiSmtp(JavaMailSender mailSender, String baseUrl, String mittente, String nomeMittente) {
        this.mailSender = mailSender;
        this.link = linkComunicazioni(baseUrl);
        this.mittente = mittente;
        this.nomeMittente = nomeMittente;
    }

    @Override
    public EsitoSpedizione spedisci(Recapito destinatario) {
        Contenuto contenuto = ModelloEmailAvviso.nuovaComunicazione(destinatario.nomeVisualizzato(), link);
        try {
            MimeMessage messaggio = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(messaggio, true, StandardCharsets.UTF_8.name());
            helper.setFrom(mittente, nomeMittente);
            helper.setTo(destinatario.email());
            helper.setSubject(contenuto.oggetto());
            helper.setText(contenuto.testo(), contenuto.html());
            mailSender.send(messaggio);
            return EsitoSpedizione.INVIATA;
        } catch (MessagingException | MailException | UnsupportedEncodingException e) {
            LOG.warn("Avviso email non spedito (trasporto=SMTP, causa={})", e.getClass().getSimpleName());
            return EsitoSpedizione.NON_RIUSCITA;
        } catch (RuntimeException e) {
            // Errore inatteso, per esempio un difetto del modello: il messaggio può contenere l'indirizzo.
            LOG.error("Avviso email non spedito per un errore inatteso (causa={})", e.getClass().getSimpleName());
            return EsitoSpedizione.NON_RIUSCITA;
        }
    }

    static String linkComunicazioni(String baseUrl) {
        String base = baseUrl.strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + PERCORSO_COMUNICAZIONI;
    }
}
