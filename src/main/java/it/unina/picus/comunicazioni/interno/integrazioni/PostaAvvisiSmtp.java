package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;

import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;
import it.unina.picus.shared.ModelloEmailLink.Misurazione;
import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/**
 * Spedisce via SMTP gli avvisi delle comunicazioni, con il testo di {@link ModelloEmailAvviso}. Il link porta alla
 * pagina della comunicazione, che chiede l'accesso e si apre solo a mittente e destinatari: l'identificativo non
 * dice nulla a chi non può entrare. Nei log finiscono solo il tipo di errore, mai l'indirizzo.
 *
 * <p>Un lotto parte su una sola connessione al server di posta. Il server dice quali messaggi ha rifiutato
 * ({@link MailSendException#getFailedMessages()}); gli altri risultano spediti. Se l'errore non dice quali, nessuno
 * risulta spedito e il lotto si riprova: la spedizione resta "almeno una volta".</p>
 */
final class PostaAvvisiSmtp implements PostaAvvisi {

    private static final Logger LOG = LoggerFactory.getLogger(PostaAvvisiSmtp.class);

    /** Pagina di una comunicazione; dopo l'accesso si torna qui. */
    private static final String PERCORSO_COMUNICAZIONI = "/comunicazioni/";

    /** Immagine che misura l'apertura (#262), seguita dal codice casuale dell'invio. */
    static final String PERCORSO_IMMAGINE = "/email/aperture/";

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
    public List<EsitoSpedizione> spedisci(List<Spedizione> spedizioni) {
        List<EsitoSpedizione> esiti = new ArrayList<>(Collections.nCopies(spedizioni.size(),
                EsitoSpedizione.NON_RIUSCITA));
        List<MimeMessage> messaggi = new ArrayList<>();
        List<Integer> posizioni = new ArrayList<>();
        for (int i = 0; i < spedizioni.size(); i++) {
            MimeMessage messaggio = prepara(spedizioni.get(i));
            if (messaggio != null) {
                messaggi.add(messaggio);
                posizioni.add(i);
            }
        }
        if (messaggi.isEmpty()) {
            return esiti;
        }
        Map<Object, Exception> rifiutati = rifiutati(messaggi);
        for (int i = 0; i < messaggi.size(); i++) {
            if (!rifiutati.containsKey(messaggi.get(i))) {
                esiti.set(posizioni.get(i), EsitoSpedizione.INVIATA);
            }
        }
        return esiti;
    }

    /** Il messaggio dell'avviso, oppure {@code null} se non si riesce a scriverlo. */
    private MimeMessage prepara(Spedizione daSpedire) {
        AvvisoPrenotato avviso = daSpedire.avviso();
        try {
            String link = spedizione.link(PERCORSO_COMUNICAZIONI + avviso.comunicazioneId());
            Contenuto contenuto = daSpedire.codiceApertura()
                    .map(codice -> ModelloEmailAvviso.misurata(avviso.genere(), avviso.motivo(), avviso.inviataIl(),
                            link, new Misurazione(spedizione.link(PERCORSO_IMMAGINE + codice),
                                    spedizione.link(ConsensiMisurazioneApi.PERCORSO_PREFERENZE))))
                    .orElseGet(() -> ModelloEmailAvviso.per(avviso.genere(), avviso.motivo(), avviso.inviataIl(),
                            link));
            return spedizione.messaggio(daSpedire.destinatario().email(), contenuto);
        } catch (MessagingException | UnsupportedEncodingException e) {
            LOG.warn("Avviso email non spedito (trasporto=SMTP, causa={})", e.getClass().getSimpleName());
            return null;
        } catch (RuntimeException e) {
            // Errore inatteso, per esempio un difetto del modello: il messaggio può contenere l'indirizzo.
            LOG.error("Avviso email non spedito per un errore inatteso (causa={})", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Spedisce i messaggi.
     *
     * @return i messaggi rifiutati dal server, vuoto se sono partiti tutti; tutti se non si sa quali
     */
    private Map<Object, Exception> rifiutati(List<MimeMessage> messaggi) {
        try {
            spedizione.spedisci(messaggi.toArray(MimeMessage[]::new));
            return Map.of();
        } catch (MailSendException e) {
            LOG.warn("Avvisi email non spediti (trasporto=SMTP, causa={}, rifiutati={} su {})",
                    e.getClass().getSimpleName(), e.getFailedMessages().size(), messaggi.size());
            return e.getFailedMessages().isEmpty() ? tutti(messaggi, e) : e.getFailedMessages();
        } catch (MailException e) {
            LOG.warn("Avvisi email non spediti (trasporto=SMTP, causa={})", e.getClass().getSimpleName());
            return tutti(messaggi, e);
        } catch (RuntimeException e) {
            LOG.error("Avvisi email non spediti per un errore inatteso (causa={})", e.getClass().getSimpleName());
            return tutti(messaggi, e);
        }
    }

    private static Map<Object, Exception> tutti(List<MimeMessage> messaggi, Exception causa) {
        Map<Object, Exception> rifiutati = new IdentityHashMap<>();
        messaggi.forEach(messaggio -> rifiutati.put(messaggio, causa));
        return rifiutati;
    }
}
