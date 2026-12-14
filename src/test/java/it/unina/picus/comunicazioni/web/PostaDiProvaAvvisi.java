package it.unina.picus.comunicazioni.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/**
 * Server di posta di prova per la suite della #261: sostituisce il confine esterno attraverso il bean pubblico
 * {@link JavaMailSender}, che l'autoconfigurazione di Spring Boot non crea quando ne esiste già uno. Il codice di
 * PICUS costruisce e spedisce i messaggi come in esercizio; qui arrivano invece di partire.
 *
 * <p>Registra ogni email accettata: il campo {@code To}, la consegna completa ({@code To}, {@code Cc} e
 * {@code Ccn}, come la vede il trasporto), l'oggetto, le parti di testo decodificate e le parti non testuali. Rifiuta
 * con {@link MailSendException}, come un server SMTP guasto, le email che raggiungerebbero un indirizzo dichiarato
 * {@linkplain #guastoPer(String) guasto}, finché non viene {@linkplain #ripristinaPer(String) ripristinato}, e conta i
 * tentativi rifiutati. Ogni test usa indirizzi propri, quindi legge solo le email filtrate per indirizzo.</p>
 */
final class PostaDiProvaAvvisi extends JavaMailSenderImpl {

    /**
     * Email accettata dal server di prova.
     *
     * @param to indirizzi del campo {@code To}
     * @param consegna tutti gli indirizzi che la ricevono: {@code To}, {@code Cc} e {@code Ccn}
     * @param oggetto oggetto dell'email
     * @param testi contenuto decodificato delle parti {@code text/*} (testo semplice e HTML)
     * @param file nomi di tutte le parti non testuali, allegate o in linea (per esempio il logo dell'impaginazione)
     * @param allegati nomi delle sole parti con disposizione {@code attachment}
     */
    record Email(List<String> to, List<String> consegna, String oggetto, List<String> testi, List<String> file,
            List<String> allegati) {

        /** {@return tutto il testo leggibile dell'email: oggetto e parti di testo} */
        String testoCompleto() {
            return oggetto + "\n" + String.join("\n", testi);
        }
    }

    /** Configurazione importata dalla suite: un solo server di prova per il contesto della suite. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Configurazione {

        @Bean
        PostaDiProvaAvvisi postaDiProvaAvvisi() {
            return new PostaDiProvaAvvisi();
        }
    }

    private final List<Email> accettate = new CopyOnWriteArrayList<>();
    private final Map<String, Integer> rifiutate = new ConcurrentHashMap<>();
    private final Set<String> guasti = ConcurrentHashMap.newKeySet();

    /**
     * Da qui in poi il server rifiuta le email dirette all'indirizzo, come un server che non risponde.
     *
     * @param indirizzo indirizzo sintetico del test
     */
    void guastoPer(String indirizzo) {
        guasti.add(indirizzo.toLowerCase());
    }

    /**
     * Da qui in poi il server accetta di nuovo le email dirette all'indirizzo.
     *
     * @param indirizzo indirizzo sintetico del test
     */
    void ripristinaPer(String indirizzo) {
        guasti.remove(indirizzo.toLowerCase());
    }

    /** Il server torna ad accettare tutti gli indirizzi, così un test non lascia guasti a quelli dopo. */
    void ripristinaTutti() {
        guasti.clear();
    }

    /**
     * Email accettate che raggiungono l'indirizzo, in {@code To}, {@code Cc} o {@code Ccn}.
     *
     * @param indirizzo indirizzo sintetico del test
     * @return email consegnate all'indirizzo, nell'ordine di arrivo
     */
    List<Email> per(String indirizzo) {
        return accettate.stream()
                .filter(email -> email.consegna().stream().anyMatch(indirizzo::equalsIgnoreCase))
                .toList();
    }

    /**
     * Tentativi rifiutati per un indirizzo guasto.
     *
     * @param indirizzo indirizzo sintetico del test
     * @return quante volte il server ha rifiutato un'email per l'indirizzo
     */
    int rifiutatePer(String indirizzo) {
        return rifiutate.getOrDefault(indirizzo.toLowerCase(), 0);
    }

    @Override
    protected void doSend(MimeMessage[] messaggi, Object[] originali) throws MailException {
        // Come il server vero, su una connessione rifiuta i soli messaggi colpiti e alla fine dice quali sono.
        Map<Object, Exception> rifiutati = new LinkedHashMap<>();
        for (MimeMessage messaggio : messaggi) {
            Email email = leggi(messaggio);
            List<String> guastiColpiti = email.consegna().stream().map(String::toLowerCase)
                    .filter(guasti::contains).toList();
            if (guastiColpiti.isEmpty()) {
                accettate.add(email);
            } else {
                guastiColpiti.forEach(indirizzo -> rifiutate.merge(indirizzo, 1, Integer::sum));
                rifiutati.put(messaggio, new MessagingException("server di posta di prova non disponibile"));
            }
        }
        if (!rifiutati.isEmpty()) {
            throw new MailSendException(rifiutati);
        }
    }

    private static Email leggi(MimeMessage messaggio) {
        try {
            messaggio.saveChanges();
            List<String> to = indirizzi(messaggio.getRecipients(Message.RecipientType.TO));
            // Come il trasporto SMTP: To, Cc e Ccn sono tutti destinatari della consegna.
            List<String> consegna = indirizzi(messaggio.getAllRecipients());
            List<String> testi = new ArrayList<>();
            List<String> file = new ArrayList<>();
            List<String> allegati = new ArrayList<>();
            visita(messaggio, testi, file, allegati);
            return new Email(to, consegna, messaggio.getSubject(), List.copyOf(testi), List.copyOf(file),
                    List.copyOf(allegati));
        } catch (MessagingException | IOException e) {
            throw new MailParseException("email di avviso non leggibile", e);
        }
    }

    private static List<String> indirizzi(Address[] elenco) {
        List<String> indirizzi = new ArrayList<>();
        if (elenco != null) {
            for (Address indirizzo : elenco) {
                indirizzi.add(indirizzo instanceof InternetAddress internet ? internet.getAddress() : indirizzo.toString());
            }
        }
        return List.copyOf(indirizzi);
    }

    private static void visita(Part parte, List<String> testi, List<String> file, List<String> allegati)
            throws MessagingException, IOException {
        Object contenuto = parte.getContent();
        if (contenuto instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                visita(multipart.getBodyPart(i), testi, file, allegati);
            }
            return;
        }
        boolean allegato = Part.ATTACHMENT.equalsIgnoreCase(parte.getDisposition());
        if (!allegato && parte.getFileName() == null && parte.isMimeType("text/*") && contenuto instanceof String testo) {
            testi.add(testo);
            return;
        }
        String nome = parte.getFileName() == null ? "(senza nome) " + parte.getContentType() : parte.getFileName();
        file.add(nome);
        if (allegato) {
            allegati.add(nome);
        }
    }
}
