package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.shared.ModelloEmailLink;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/**
 * Spedisce via SMTP l'avviso di una comunicazione, con il testo di {@link ModelloEmailAvviso}. Il link porta alla
 * pagina della comunicazione, che chiede l'accesso e si apre solo a mittente e destinatari: l'identificativo non
 * dice nulla a chi non può entrare. Nei log finiscono solo il tipo di errore, mai l'indirizzo.
 */
final class PostaAvvisiSmtp implements PostaAvvisi {

    private static final Logger LOG = LoggerFactory.getLogger(PostaAvvisiSmtp.class);

    /** Pagina di una comunicazione; dopo l'accesso si torna qui. */
    private static final String PERCORSO_COMUNICAZIONI = "/comunicazioni/";

    private final JavaMailSender mailSender;
    private final String base;
    private final String mittente;
    private final String nomeMittente;

    /**
     * Crea l'adattatore con i valori della configurazione ({@link ConfigurazionePostaAvvisi}).
     *
     * @param mailSender client SMTP
     * @param baseUrl indirizzo pubblico dell'applicazione, base dei link
     * @param mittente indirizzo del mittente
     * @param nomeMittente nome mostrato del mittente
     */
    PostaAvvisiSmtp(JavaMailSender mailSender, String baseUrl, String mittente, String nomeMittente) {
        this.mailSender = mailSender;
        this.base = senzaBarraFinale(baseUrl);
        this.mittente = mittente;
        this.nomeMittente = nomeMittente;
    }

    @Override
    public EsitoSpedizione spedisci(Recapito destinatario, AvvisoPrenotato avviso) {
        try {
            Contenuto contenuto = ModelloEmailAvviso.per(avviso.genere(), avviso.motivo(), avviso.inviataIl(),
                    base + PERCORSO_COMUNICAZIONI + avviso.comunicazioneId());
            MimeMessage messaggio = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(messaggio, true, StandardCharsets.UTF_8.name());
            helper.setFrom(mittente, nomeMittente);
            helper.setTo(destinatario.email());
            ModelloEmailLink.scrivi(helper, contenuto);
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

    private static String senzaBarraFinale(String baseUrl) {
        String base = baseUrl.strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }
}
