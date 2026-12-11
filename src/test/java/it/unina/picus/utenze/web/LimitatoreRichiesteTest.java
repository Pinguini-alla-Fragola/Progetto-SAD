package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/*
Limite delle richieste di recupero password per indirizzo (US #33, regole-accessi.md): al massimo 3 richieste in
5 minuti, soglia ancora da validare con il PO. Test unitari senza Spring, con un orologio finto scritto a mano.
Le soglie sono costruite qui con gli stessi valori del bean di produzione.
*/
@Tag("unit")
@DisplayName("Limitatore delle richieste di recupero password")
class LimitatoreRichiesteTest {

    private static final int MAX = 3;
    private static final Duration FINESTRA = Duration.ofMinutes(5);
    private static final Instant T0 = Instant.parse("2026-11-24T09:00:00Z");
    private static final Duration UN_MS = Duration.ofMillis(1);
    private static final String EMAIL = "utente@picus.test";
    private static final String ALTRO = "b@picus.test";
    private static final int INDIRIZZI_RICORDATI = 10_000;
    private static final int RICHIESTE_CONCORRENTI = 20;
    private static final long ATTESA_MASSIMA_SECONDI = 30;

    private OrologioFinto orologio;
    private LimitatoreRichieste limitatore;

    @BeforeEach
    void prepara() {
        orologio = new OrologioFinto(T0);
        limitatore = new LimitatoreRichieste(orologio, MAX, FINESTRA, INDIRIZZI_RICORDATI);
    }

    @Test
    @DisplayName("Le prime tre richieste sono ammesse, la quarta no")
    void quartaRichiestaRifiutata() {
        assertThat(ammettiFinoAlMassimo(limitatore, EMAIL)).as("prime tre richieste").allSatisfy(
                ammissione -> assertThat(ammissione).isPresent());
        assertThat(limitatore.ammetti(EMAIL)).as("quarta richiesta").isEmpty();
    }

    @Test
    @DisplayName("Una richiesta conta per 5 minuti esatti: a 5 minuti è ancora nel limite, 1 ms dopo non più")
    void confineDellaFinestra() {
        ammettiFinoAlMassimo(limitatore, EMAIL);

        orologio.imposta(T0.plus(FINESTRA));
        assertThat(limitatore.ammetti(EMAIL)).as("a 5 minuti esatti").isEmpty();

        orologio.imposta(T0.plus(FINESTRA).plus(UN_MS));
        assertThat(limitatore.ammetti(EMAIL)).as("1 ms dopo la finestra").isPresent();
    }

    @Test
    @DisplayName("I rifiuti non allungano l'attesa")
    void rifiutiNonContano() {
        ammettiFinoAlMassimo(limitatore, EMAIL);
        orologio.imposta(T0.plus(Duration.ofMinutes(4)));
        assertThat(limitatore.ammetti(EMAIL)).as("rifiutata dentro la finestra").isEmpty();

        orologio.imposta(T0.plus(FINESTRA).plus(UN_MS));
        assertThat(limitatore.ammetti(EMAIL)).as("ammessa dopo la finestra delle prime").isPresent();
    }

    @Test
    @DisplayName("Il limite è per indirizzo: un altro indirizzo non ne risente")
    void indirizziIndipendenti() {
        ammettiFinoAlMassimo(limitatore, EMAIL);

        assertThat(limitatore.ammetti("altro@picus.test")).isPresent();
    }

    @Test
    @DisplayName("Rilasciare un'ammissione libera esattamente quella: le altre contano fino alla loro scadenza")
    void rilascioEsatto() {
        // Tre prenotazioni a istanti diversi, così si vede quale resta in coda
        Optional<LimitatoreRichieste.Ammissione> prima = limitatore.ammetti(EMAIL); // T0
        orologio.imposta(T0.plus(Duration.ofMinutes(1)));
        assertThat(limitatore.ammetti(EMAIL)).as("seconda, T0 + 1 min").isPresent();
        orologio.imposta(T0.plus(Duration.ofMinutes(2)));
        assertThat(limitatore.ammetti(EMAIL)).as("terza, T0 + 2 min").isPresent();
        assertThat(limitatore.ammetti(EMAIL)).as("oltre il massimo").isEmpty();

        limitatore.rilascia(prima.orElseThrow());
        limitatore.rilascia(prima.orElseThrow()); // un secondo rilascio della stessa resta senza effetto

        // Si libera un solo posto: in coda seconda, terza e quarta
        assertThat(limitatore.ammetti(EMAIL)).as("quarta, T0 + 2 min").isPresent();
        assertThat(limitatore.ammetti(EMAIL)).as("il secondo rilascio non libera un altro posto").isEmpty();

        // Quando sarebbe scaduta la prima non si libera nulla: era lei quella rilasciata
        orologio.imposta(T0.plus(FINESTRA).plus(UN_MS));
        assertThat(limitatore.ammetti(EMAIL)).as("è stata rilasciata un'altra prenotazione").isEmpty();

        // La seconda conta fino alla sua scadenza
        orologio.imposta(T0.plus(Duration.ofMinutes(1)).plus(FINESTRA).plus(UN_MS));
        assertThat(limitatore.ammetti(EMAIL)).as("scaduta la seconda").isPresent();
        assertThat(limitatore.ammetti(EMAIL)).as("terza e quarta contano ancora").isEmpty();
    }

    @Test
    @DisplayName("A mappa piena dimentica l'indirizzo usato meno di recente, non il primo inserito")
    void mappaPiena() {
        LimitatoreRichieste piccolo = new LimitatoreRichieste(orologio, MAX, FINESTRA, 2);
        IntStream.range(0, MAX).forEach(n -> {
            piccolo.ammetti(EMAIL);
            piccolo.ammetti(ALTRO);
        });
        // EMAIL è il primo inserito ma, usato di nuovo, diventa il più recente
        assertThat(piccolo.ammetti(EMAIL)).as("EMAIL ha esaurito le richieste").isEmpty();

        assertThat(piccolo.ammetti("c@picus.test")).as("indirizzo nuovo a mappa piena").isPresent();

        // Dimenticato b, il meno recente; EMAIL ricorda ancora le sue tre richieste
        assertThat(piccolo.ammetti(EMAIL)).as("dimenticato il primo inserito invece del meno recente").isEmpty();
        assertThat(piccolo.ammetti(ALTRO)).as("b doveva ripartire da zero").isPresent();
    }

    @Test
    @DisplayName("Venti richieste concorrenti sullo stesso indirizzo: ne passano esattamente tre")
    void richiesteConcorrenti() throws InterruptedException {
        // Le richieste partono insieme: ognuna attende che tutte siano pronte.
        CyclicBarrier via = new CyclicBarrier(RICHIESTE_CONCORRENTI);
        Callable<Boolean> richiesta = () -> {
            via.await();
            return limitatore.ammetti(EMAIL).isPresent();
        };
        List<Future<Boolean>> esiti;
        try (ExecutorService pool = Executors.newFixedThreadPool(RICHIESTE_CONCORRENTI)) {
            esiti = pool.invokeAll(Collections.nCopies(RICHIESTE_CONCORRENTI, richiesta),
                    ATTESA_MASSIMA_SECONDI, TimeUnit.SECONDS);
        }

        assertThat(esiti).extracting(Future::resultNow).filteredOn(Boolean::booleanValue).hasSize(MAX);
    }

    @Test
    @DisplayName("Il bean di produzione applica 3 richieste in 5 minuti")
    void sogliaDelBeanDiProduzione() {
        LimitatoreRichieste bean = new ConfigurazioneLimitatori().limitatoreRecuperoPassword(orologio);

        assertThat(ammettiFinoAlMassimo(bean, EMAIL)).as("prime tre richieste").allSatisfy(
                ammissione -> assertThat(ammissione).isPresent());
        assertThat(bean.ammetti(EMAIL)).as("quarta richiesta").isEmpty();
        orologio.imposta(T0.plus(FINESTRA).plus(UN_MS));
        assertThat(bean.ammetti(EMAIL)).as("dopo la finestra").isPresent();
    }

    /** Esaurisce le richieste ammesse per l'indirizzo e restituisce gli esiti. */
    private static List<Optional<LimitatoreRichieste.Ammissione>> ammettiFinoAlMassimo(
            LimitatoreRichieste limitatore, String indirizzo) {
        return IntStream.range(0, MAX).mapToObj(n -> limitatore.ammetti(indirizzo)).toList();
    }

    /** Fake manuale dell'orologio: l'istante cambia solo quando il test lo decide. */
    private static final class OrologioFinto extends Clock {
        private volatile Instant istante;

        OrologioFinto(Instant iniziale) {
            this.istante = iniziale;
        }

        void imposta(Instant nuovo) {
            this.istante = nuovo;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }

        @Override
        public Instant instant() {
            return istante;
        }
    }
}
