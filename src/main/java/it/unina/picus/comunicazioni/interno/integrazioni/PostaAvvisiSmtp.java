package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.UnsupportedEncodingException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;
import jakarta.mail.MessagingException;

/**
 * Spedisce via SMTP l'avviso di una comunicazione, con il testo di {@link ModelloEmailAvviso}. Il link porta alla
 * pagina della comunicazione, che chiede l'accesso e si apre solo a mittente e destinatari: l'identificativo non
 * dice nulla a chi non può entrare. Nei log finiscono solo il tipo di errore, mai l'indirizzo.
 */
final class PostaAvvisiSmtp implements PostaAvvisi {

    private static final Logger LOG = LoggerFactory.getLogger(PostaAvvisiSmtp.class);

    /** Pagina di una comunicazione; dopo l'accesso si torna qui. */
    private static final String PERCORSO_COMUNICAZIONI = "/comunicazioni/";

    private final SpedizioneEmail spedizione;

    /**
     * Crea l'adattatore ({@link ConfigurazionePostaAvvisi}).
     *
     * @param spedizione infrastruttura comune delle email
     */
    PostaAvvisiSmtp(SpedizioneEmail spedizione) {
        this.spedizione = spedizione;
    }

    @Override
    public EsitoSpedizione spedisci(Recapito destinatario, AvvisoPrenotato avviso) {
        try {
            Contenuto contenuto = ModelloEmailAvviso.per(avviso.genere(), avviso.motivo(), avviso.inviataIl(),
                    spedizione.link(PERCORSO_COMUNICAZIONI + avviso.comunicazioneId()));
            spedizione.spedisci(spedizione.messaggio(destinatario.email(), contenuto));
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

}
