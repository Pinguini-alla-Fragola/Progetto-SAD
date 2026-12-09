package it.unina.picus.comunicazioni.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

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
 * <p>Registra ogni email accettata (destinatari, oggetto, parti di testo decodificate e numero di allegati) e
 * rifiuta con {@link MailSendException}, come un server SMTP guasto, quelle dirette a un indirizzo dichiarato
 * {@linkplain #guastoPer(String) guasto}. Conta anche i tentativi rifiutati, per verificare che una ripetizione non
 * provochi spedizioni in più. Ogni test usa indirizzi propri, quindi legge solo le email filtrate per indirizzo.</p>
 */
final class PostaDiProvaAvvisi extends JavaMailSenderImpl {

    /**
     * Email accettata dal server di prova.
     *
     * @param destinatari indirizzi {@code To}
     * @param oggetto oggetto dell'email
     * @param testi contenuto decodificato delle parti {@code text/*} (testo semplice e HTML)
     * @param file nomi di tutte le parti non testuali, allegate o in linea (per esempio il logo dell'impaginazione)
     * @param allegati nomi delle sole parti con disposizione {@code attachment}
     */
    record Email(List<String> destinatari, String oggetto, List<String> testi, List<String> file,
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
     * Email accettate per un indirizzo.
     *
     * @param indirizzo indirizzo sintetico del test
     * @return email accettate, nell'ordine di arrivo
     */
    List<Email> per(String indirizzo) {
        Predicate<Email> diretta = email -> email.destinatari().stream().anyMatch(indirizzo::equalsIgnoreCase);
        return accettate.stream().filter(diretta).toList();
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
        for (MimeMessage messaggio : messaggi) {
            Email email = leggi(messaggio);
            List<String> guastiColpiti = email.destinatari().stream().map(String::toLowerCase)
                    .filter(guasti::contains).toList();
            if (!guastiColpiti.isEmpty()) {
                guastiColpiti.forEach(indirizzo -> rifiutate.merge(indirizzo, 1, Integer::sum));
                throw new MailSendException("server di posta di prova non disponibile");
            }
            accettate.add(email);
        }
    }

    private static Email leggi(MimeMessage messaggio) {
        try {
            messaggio.saveChanges();
            List<String> destinatari = new ArrayList<>();
            Address[] to = messaggio.getRecipients(Message.RecipientType.TO);
            if (to != null) {
                for (Address indirizzo : to) {
                    destinatari.add(((InternetAddress) indirizzo).getAddress());
                }
            }
            List<String> testi = new ArrayList<>();
            List<String> file = new ArrayList<>();
            List<String> allegati = new ArrayList<>();
            visita(messaggio, testi, file, allegati);
            return new Email(List.copyOf(destinatari), messaggio.getSubject(), List.copyOf(testi), List.copyOf(file),
                    List.copyOf(allegati));
        } catch (MessagingException | IOException e) {
            throw new MailParseException("email di avviso non leggibile", e);
        }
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
