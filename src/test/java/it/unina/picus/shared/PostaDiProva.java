package it.unina.picus.shared;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

import it.unina.picus.utenze.interno.applicazione.AvvisoSicurezza;
import it.unina.picus.utenze.interno.applicazione.InvioEmail;

/**
 * Posta di prova al posto di {@link InvioEmail}, comune a tutti i contesti di {@link PostgresqlDiProva}.
 *
 * <p>Registra ogni email con il token in chiaro, che nel database non c'è: è l'unico modo per leggere il link
 * consegnato. Distingue i <em>tentativi</em> (ogni chiamata, anche quelle rifiutate) dalle email
 * <em>consegnate</em>. Può simulare un server SMTP guasto per un indirizzo o per tutti, rispondendo come
 * l'adattatore SMTP con {@link IllegalStateException}, e può eseguire un comportamento del test prima di ogni
 * invio (per esempio fermarsi su un latch). Come l'adattatore dei log è simulata, finché il test non dice il
 * contrario con {@link #simulata(boolean)}.</p>
 *
 * <p>È un fake scritto a mano e non un mock di Mockito: è un solo bean per tutti i test, quindi non crea contesti
 * Spring in più, e registra in modo affidabile anche le email spedite dagli esecutori in secondo piano.
 * {@link Azzeramento}, registrato in {@code META-INF/spring.factories}, la riporta allo stato di partenza prima e
 * dopo ogni test, come Spring fa con i mock: un guasto o una posta non simulata non passano al test successivo.</p>
 *
 * <p>Le consegne partono anche dagli esecutori in secondo piano, che possono essere ancora a metà di un invio
 * quando il test finisce. Ogni azzeramento apre una nuova <em>epoca</em>: un invio registra le proprie email solo
 * se l'epoca in cui è iniziato è ancora quella corrente, quindi una consegna iniziata prima dell'azzeramento non
 * entra mai negli elenchi del test successivo.</p>
 */
public class PostaDiProva implements InvioEmail {

    /** Tipo di email con link. */
    public enum Tipo { ATTIVAZIONE, RECUPERO }

    /** Email con link, tentata o consegnata. */
    public record Email(Tipo tipo, String destinatario, String nome, String token) { }

    /** Avviso di sicurezza consegnato. */
    public record Avviso(String destinatario, AvvisoSicurezza avviso) { }

    /** Azione del test eseguita prima di ogni invio di un link; un'eccezione fa fallire l'invio. */
    @FunctionalInterface
    public interface Comportamento {
        void prima(Email email) throws Exception;
    }

    /** Azzera la posta di prova del contesto prima e dopo ogni metodo di test. */
    public static final class Azzeramento extends AbstractTestExecutionListener {

        @Override
        public int getOrder() {
            // Subito dopo l'iniezione delle dipendenze, prima dei listener delle transazioni e degli script SQL.
            return 2_100;
        }

        @Override
        public void beforeTestMethod(TestContext contesto) {
            azzera(contesto);
        }

        @Override
        public void afterTestMethod(TestContext contesto) {
            azzera(contesto);
        }

        private static void azzera(TestContext contesto) {
            if (contesto.hasApplicationContext()) {
                contesto.getApplicationContext().getBeanProvider(PostaDiProva.class).ifAvailable(PostaDiProva::azzera);
            }
        }
    }

    private static final Comportamento NESSUNO = email -> { };

    private final List<Email> tentate = new CopyOnWriteArrayList<>();
    private final List<Email> consegnate = new CopyOnWriteArrayList<>();
    private final List<Email> rifiutate = new CopyOnWriteArrayList<>();
    private final List<Avviso> avvisi = new CopyOnWriteArrayList<>();
    private final Set<String> guasti = ConcurrentHashMap.newKeySet();
    private final Set<String> sentinelle = ConcurrentHashMap.newKeySet();
    private volatile boolean guastoTotale;
    private volatile boolean simulata = true;
    private volatile Comportamento comportamento = NESSUNO;
    /** Cresce a ogni azzeramento; si legge e si cambia solo dentro i blocchi sincronizzati. */
    private long epoca;

    @Override
    public void inviaLinkAttivazione(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        invia(new Email(Tipo.ATTIVAZIONE, emailDestinatario, nomeDestinatario, tokenInChiaro));
    }

    @Override
    public void inviaLinkResetPassword(String emailDestinatario, String nomeDestinatario, String tokenInChiaro) {
        invia(new Email(Tipo.RECUPERO, emailDestinatario, nomeDestinatario, tokenInChiaro));
    }

    @Override
    public void inviaAvvisoSicurezza(String emailDestinatario, AvvisoSicurezza avviso) {
        // Stesso controllo dell'epoca dei link, anche se qui fra l'inizio e la registrazione non c'è nulla.
        registra(avvisi, new Avviso(emailDestinatario, avviso), epocaCorrente());
    }

    @Override
    public boolean isSimulato() {
        return simulata;
    }

    private void invia(Email email) {
        long inizio = epocaCorrente();
        registra(tentate, email, inizio);
        try {
            comportamento.prima(email);
            if (guastoTotale || guasti.contains(email.destinatario())) {
                throw new IllegalStateException("Server di posta non disponibile (prova)");
            }
        } catch (RuntimeException e) {
            registra(rifiutate, email, inizio);
            throw e;
        } catch (Exception e) {
            registra(rifiutate, email, inizio);
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException(e);
        }
        registra(consegnate, email, inizio);
    }

    private synchronized long epocaCorrente() {
        return epoca;
    }

    /** Registra l'email o l'avviso solo se l'invio è iniziato dopo l'ultimo azzeramento. */
    private synchronized <T> void registra(List<T> elenco, T email, long epocaDellInvio) {
        if (epocaDellInvio == epoca) {
            elenco.add(email);
            notifyAll();
        }
    }

    // comportamento

    /** Da qui in poi gli invii all'indirizzo falliscono, come con un server di posta in errore. */
    public void rifiuta(String indirizzo) {
        guasti.add(indirizzo);
    }

    /** Da qui in poi tutti gli invii di link falliscono. */
    public void rifiutaTutte() {
        guastoTotale = true;
    }

    /** Da qui in poi la posta accetta di nuovo tutti gli indirizzi. */
    public void accettaTutte() {
        guastoTotale = false;
        guasti.clear();
    }

    /** Esegue {@code azione} prima di ogni invio di un link, al posto di quella impostata prima. */
    public void prima(Comportamento azione) {
        comportamento = Objects.requireNonNull(azione);
    }

    /** {@code false} fa rispondere la posta come un server SMTP vero, {@code true} come l'adattatore dei log. */
    public void simulata(boolean valore) {
        simulata = valore;
    }

    /** Segna un indirizzo di controllo, che {@link #recuperiConsegnatiTranneSentinelle()} non riporta. */
    public void segnaSentinella(String indirizzo) {
        sentinelle.add(indirizzo);
    }

    /** Dimentica le email registrate finora, senza cambiare il comportamento. */
    public synchronized void dimenticaEmail() {
        tentate.clear();
        consegnate.clear();
        rifiutate.clear();
        avvisi.clear();
    }

    /** Dimentica le email e torna al comportamento di partenza: simulata, senza guasti né azioni. */
    public synchronized void azzera() {
        // Nuova epoca: gli invii ancora in corso, iniziati nel test precedente, non registreranno più nulla.
        epoca++;
        comportamento = NESSUNO;
        simulata = true;
        accettaTutte();
        sentinelle.clear();
        dimenticaEmail();
    }

    // letture

    /** Tutti i link di attivazione tentati, consegnati o rifiutati, nell'ordine di invio. */
    public List<Email> attivazioniTentate() {
        return filtra(tentate, e -> e.tipo() == Tipo.ATTIVAZIONE);
    }

    /** Link di attivazione tentati per l'indirizzo, consegnati o rifiutati. */
    public List<Email> attivazioniTentate(String indirizzo) {
        return filtra(tentate, e -> e.tipo() == Tipo.ATTIVAZIONE && e.destinatario().equals(indirizzo));
    }

    /** Link di attivazione consegnati all'indirizzo. */
    public List<Email> attivazioniConsegnate(String indirizzo) {
        return filtra(consegnate, e -> e.tipo() == Tipo.ATTIVAZIONE && e.destinatario().equals(indirizzo));
    }

    /** Link di attivazione per l'indirizzo che la posta ha rifiutato. */
    public List<Email> attivazioniRifiutate(String indirizzo) {
        return filtra(rifiutate, e -> e.tipo() == Tipo.ATTIVAZIONE && e.destinatario().equals(indirizzo));
    }

    /** Link di recupero per l'indirizzo che la posta ha rifiutato. */
    public List<Email> recuperiRifiutati(String indirizzo) {
        return filtra(rifiutate, e -> e.tipo() == Tipo.RECUPERO && e.destinatario().equals(indirizzo));
    }

    /** Link di recupero tentati per l'indirizzo, consegnati o rifiutati. */
    public List<Email> recuperiTentati(String indirizzo) {
        return filtra(tentate, e -> e.tipo() == Tipo.RECUPERO && e.destinatario().equals(indirizzo));
    }

    /** Link di recupero consegnati all'indirizzo. */
    public List<Email> recuperiConsegnati(String indirizzo) {
        return filtra(consegnate, e -> e.tipo() == Tipo.RECUPERO && e.destinatario().equals(indirizzo));
    }

    /** Link di recupero consegnati, tranne quelli agli indirizzi di controllo. */
    public List<Email> recuperiConsegnatiTranneSentinelle() {
        return filtra(consegnate, e -> e.tipo() == Tipo.RECUPERO && !sentinelle.contains(e.destinatario()));
    }

    /** Avvisi di sicurezza consegnati all'indirizzo. */
    public List<Avviso> avvisiA(String indirizzo) {
        return avvisi.stream().filter(a -> a.destinatario().equals(indirizzo)).toList();
    }

    // attese, per le email spedite in secondo piano

    /**
     * Attende almeno {@code attesi} link di attivazione tentati per l'indirizzo e ne restituisce i token,
     * nell'ordine di invio.
     */
    public List<String> attendiAttivazioni(String indirizzo, int attesi, Duration massimo) {
        attendi(() -> attivazioniTentate(indirizzo).size() >= attesi,
                "meno di " + attesi + " link di attivazione per " + indirizzo + " entro " + massimo, massimo);
        return attivazioniTentate(indirizzo).stream().map(Email::token).toList();
    }

    /** Attende almeno {@code attesi} link di recupero consegnati all'indirizzo. */
    public void attendiRecuperi(String indirizzo, int attesi, Duration massimo) {
        attendi(() -> recuperiConsegnati(indirizzo).size() >= attesi,
                "meno di " + attesi + " link di recupero per " + indirizzo + " entro " + massimo, massimo);
    }

    /** Attende almeno {@code attesi} link di attivazione consegnati all'indirizzo. */
    public void attendiAttivazioniConsegnate(String indirizzo, int attesi, Duration massimo) {
        attendi(() -> attivazioniConsegnate(indirizzo).size() >= attesi,
                "meno di " + attesi + " link di attivazione consegnati a " + indirizzo + " entro " + massimo, massimo);
    }

    private synchronized void attendi(BooleanSupplier condizione, String errore,
            Duration massimo) {
        long limite = System.nanoTime() + massimo.toNanos();
        try {
            while (!condizione.getAsBoolean()) {
                long resta = limite - System.nanoTime();
                if (resta <= 0) {
                    throw new AssertionError("Posta di prova: " + errore);
                }
                TimeUnit.NANOSECONDS.timedWait(this, resta);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("attesa della posta interrotta", e);
        }
    }

    private static List<Email> filtra(List<Email> elenco, Predicate<Email> condizione) {
        return elenco.stream().filter(condizione).toList();
    }
}
