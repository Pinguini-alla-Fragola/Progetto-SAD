package it.unina.picus.utenze.interno.integrazioni;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;

import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.interno.applicazione.AvvisoSicurezza;
import it.unina.picus.utenze.interno.applicazione.InvioEmail;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import jakarta.mail.MessagingException;

/** Spedisce via SMTP le email di utenze: link monouso e avvisi dopo un cambio delle credenziali. */
class InvioEmailSmtp implements InvioEmail {

    private static final Logger LOG = LoggerFactory.getLogger(InvioEmailSmtp.class);

    private static final String PERCORSO_ATTIVAZIONE = "/attiva";
    private static final String PERCORSO_RECUPERO = "/recupera";
    private static final String PERCORSO_ACCESSO = "/login";

    private final SpedizioneEmail spedizione;
    private final Duration validitaAttivazione;

    /**
     * Crea l'adattatore.
     *
     * @param spedizione infrastruttura comune delle email
     * @param validitaAttivazione durata del link di attivazione, scritta nell'email
     */
    InvioEmailSmtp(SpedizioneEmail spedizione, Duration validitaAttivazione) {
        this.spedizione = spedizione;
        this.validitaAttivazione = validitaAttivazione;
    }

    @Override
    public void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        String link = link(PERCORSO_ATTIVAZIONE, tokenInChiaro);
        spedisci(emailDestinatario,
                ModelloEmailUtenze.attivazione(nomeDestinatario, emailDestinatario, link, validitaAttivazione),
                "attivazione");
    }

    @Override
    public void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        String link = link(PERCORSO_RECUPERO, tokenInChiaro);
        spedisci(emailDestinatario, ModelloEmailUtenze.recuperoPassword(emailDestinatario, link,
                RecuperoPasswordService.DURATA_VALIDITA), "recupero password");
    }

    @Override
    public void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso) {
        spedisci(emailDestinatario, ModelloEmailAvviso.di(avviso, emailDestinatario,
                spedizione.link(PERCORSO_ACCESSO)), "avviso di sicurezza");
    }

    /** Spedisce il messaggio; in caso di errore registra solo il tipo di email e la causa, mai indirizzo o link. */
    private void spedisci(String emailDestinatario, Contenuto contenuto, String tipoEmail) {
        try {
            spedizione.spedisci(spedizione.messaggio(emailDestinatario, contenuto));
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
    private String link(String percorso, String tokenInChiaro) {
        return spedizione.link(percorso) + "#token=" + URLEncoder.encode(tokenInChiaro, StandardCharsets.UTF_8);
    }
}
