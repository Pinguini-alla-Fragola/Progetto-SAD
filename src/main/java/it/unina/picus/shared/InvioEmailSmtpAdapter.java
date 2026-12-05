package it.unina.picus.shared;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Spedisce via SMTP le email con un link monouso, con i testi di {@link ModelloEmailLink}. */
public class InvioEmailSmtpAdapter implements InvioEmail {

    private static final Logger LOG = LoggerFactory.getLogger(InvioEmailSmtpAdapter.class);

    private static final String PERCORSO_ATTIVAZIONE = "/attiva";
    private static final String PERCORSO_RECUPERO = "/recupera";

    private final JavaMailSender mailSender;
    private final String baseUrl;
    private final String mittente;
    private final String nomeMittente;

    /**
     * Crea l'adattatore; i valori vengono dalla configurazione ({@link ConfigurazioneInvioEmail}).
     *
     * @param mailSender client SMTP
     * @param baseUrl indirizzo pubblico dell'applicazione, base dei link
     * @param mittente indirizzo del mittente
     * @param nomeMittente nome mostrato del mittente
     */
    public InvioEmailSmtpAdapter(JavaMailSender mailSender, String baseUrl, String mittente, String nomeMittente) {
        this.mailSender = mailSender;
        this.baseUrl = baseUrl;
        this.mittente = mittente;
        this.nomeMittente = nomeMittente;
    }

    @Override
    public void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        String link = costruisciLink(PERCORSO_ATTIVAZIONE, tokenInChiaro);
        spedisci(emailDestinatario, ModelloEmailLink.attivazione(nomeDestinatario, emailDestinatario, link),
                "attivazione");
    }

    @Override
    public void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        String link = costruisciLink(PERCORSO_RECUPERO, tokenInChiaro);
        ModelloEmailLink.Contenuto contenuto = ModelloEmailLink.recuperoPassword(nomeDestinatario, link);
        spedisci(emailDestinatario, contenuto, "recupero password");
    }

    /** Spedisce il messaggio; in caso di errore registra solo il tipo di email e la causa, mai indirizzo o link. */
    private void spedisci(String emailDestinatario, ModelloEmailLink.Contenuto contenuto, String tipoEmail) {
        try {
            MimeMessage messaggio = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(messaggio, true, StandardCharsets.UTF_8.name());

            helper.setFrom(mittente, nomeMittente);
            helper.setTo(emailDestinatario);
            helper.setSubject(contenuto.oggetto());
            helper.setText(contenuto.testo(), contenuto.html());

            mailSender.send(messaggio);
            LOG.info("Email di {} inviata con successo (trasporto=SMTP)", tipoEmail);

        } catch (MessagingException | MailException | UnsupportedEncodingException e) {
            LOG.error("Invio email di {} fallito (trasporto=SMTP, causa={})", tipoEmail, e.getClass().getSimpleName());
            throw new IllegalStateException("Impossibile inviare l'email di " + tipoEmail, e);
        }
    }

    /**
     * Il token va nel frammento dell'URL ({@code #token=}): il browser non lo invia al server, quindi non compare
     * nei log di accesso né nell'header Referer. Lo legge e lo verifica lo script della pagina.
     */
    private String costruisciLink(String percorso, String tokenInChiaro) {
        String baseNormalizzata = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String tokenEncoded = URLEncoder.encode(tokenInChiaro, StandardCharsets.UTF_8);
        return baseNormalizzata + percorso + "#token=" + tokenEncoded;
    }
}
