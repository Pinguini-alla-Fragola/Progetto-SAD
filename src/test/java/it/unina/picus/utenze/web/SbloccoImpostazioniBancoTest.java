package it.unina.picus.utenze.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@DisplayName("Sblocco delle impostazioni del Banco nella sessione")
class SbloccoImpostazioniBancoTest {

    private static final String PASSWORD = "impostazioni-di-prova-42";
    private static final Instant INIZIO = Instant.parse("2026-12-05T10:00:00Z");

    private final OrologioMobile orologio = new OrologioMobile(INIZIO);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @AfterEach
    void pulisci() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Senza password configurata la protezione è spenta e tutto è consentito")
    void senzaPassword() {
        var sblocco = sblocco("");
        accediCome("banco-1");
        assertFalse(sblocco.protezioneAttiva());
        assertTrue(sblocco.consente(new MockHttpServletRequest()));
    }

    @Test
    @DisplayName("Con la password configurata una sessione nuova è bloccata")
    void bloccataAllInizio() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var richiesta = richiesta(new MockHttpSession());
        assertTrue(sblocco.protezioneAttiva());
        assertFalse(sblocco.consente(richiesta));
        assertEquals(Optional.empty(), sblocco.scadenza(richiesta));
    }

    @Test
    @DisplayName("Lo sblocco dura 15 minuti dall'ultima richiesta consentita e si rinnova a ogni uso")
    void scadenzaScorrevole() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        assertEquals(INIZIO.plus(Duration.ofMinutes(15)), sblocco.sblocca(richiesta(sessione)));

        orologio.avanza(Duration.ofMinutes(14));
        assertTrue(sblocco.consente(richiesta(sessione)));
        orologio.avanza(Duration.ofMinutes(14));
        assertTrue(sblocco.consente(richiesta(sessione)), "rinnovato dalla richiesta precedente");
        orologio.avanza(Duration.ofMinutes(15));
        assertFalse(sblocco.consente(richiesta(sessione)), "15 minuti senza richieste");
        assertEquals(Optional.empty(), sblocco.scadenza(richiesta(sessione)));
    }

    @Test
    @DisplayName("La lettura dello stato non rinnova lo sblocco")
    void statoSenzaRinnovo() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        Instant scadenza = sblocco.sblocca(richiesta(sessione));
        orologio.avanza(Duration.ofMinutes(10));
        assertEquals(Optional.of(scadenza), sblocco.scadenza(richiesta(sessione)));
        orologio.avanza(Duration.ofMinutes(5));
        assertFalse(sblocco.consente(richiesta(sessione)));
    }

    @Test
    @DisplayName("Lo sblocco vale solo per l'account che l'ha ottenuto")
    void legatoAllAccount() {
        var sblocco = sblocco(PASSWORD);
        var sessione = new MockHttpSession();
        accediCome("banco-1");
        sblocco.sblocca(richiesta(sessione));
        accediCome("banco-2");
        assertFalse(sblocco.consente(richiesta(sessione)));
    }

    @Test
    @DisplayName("Lo sblocco cambia l'identificativo della sessione")
    void nuovoIdentificativo() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String prima = sessione.getId();
        sblocco.sblocca(richiesta(sessione));
        assertFalse(prima.equals(sessione.getId()));
    }

    @Test
    @DisplayName("«Blocca» toglie lo sblocco; senza sessione nulla è consentito")
    void bloccaESenzaSessione() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        sblocco.sblocca(richiesta(sessione));
        sblocco.blocca(richiesta(sessione));
        assertFalse(sblocco.consente(richiesta(sessione)));
        assertFalse(sblocco.consente(new MockHttpServletRequest()));
    }

    @Test
    @DisplayName("Senza autenticazione nessuno sblocco è consentito")
    void senzaAutenticazione() {
        var sblocco = sblocco(PASSWORD);
        assertFalse(sblocco.consente(richiesta(new MockHttpSession())));
        assertThrows(IllegalStateException.class, () -> sblocco.sblocca(richiesta(new MockHttpSession())));
    }

    @Test
    @DisplayName("Un'inattività nulla o negativa ferma l'avvio")
    void inattivitaNonValida() {
        var password = new PasswordImpostazioni(encoder, PASSWORD);
        assertThrows(IllegalStateException.class,
                () -> new SbloccoImpostazioniBanco(password, orologio, Duration.ZERO));
        assertThrows(IllegalStateException.class,
                () -> new SbloccoImpostazioniBanco(password, orologio, Duration.ofMinutes(-1)));
    }

    @Test
    @DisplayName("Lo stato dice se la protezione è attiva e dopo quanti minuti si richiude")
    void stato() {
        accediCome("banco-1");
        var richiesta = richiesta(new MockHttpSession());
        var sblocco = sblocco(PASSWORD);
        var stato = sblocco.stato(richiesta);
        assertTrue(stato.protezioneAttiva());
        assertFalse(stato.sbloccate());
        assertEquals(0, stato.secondiRimanenti());
        assertEquals(15, stato.minutiInattivita());

        sblocco.sblocca(richiesta);
        assertEquals(900, sblocco.stato(richiesta).secondiRimanenti());
        orologio.avanza(Duration.ofSeconds(890));
        var quasiScaduto = sblocco.stato(richiesta);
        assertTrue(quasiScaduto.sbloccate());
        assertEquals(10, quasiScaduto.secondiRimanenti(), "i secondi seguono l'orologio del server, senza rinnovo");
        orologio.avanza(Duration.ofSeconds(10));
        assertFalse(sblocco.stato(richiesta).sbloccate());
        assertEquals(0, sblocco.stato(richiesta).secondiRimanenti());

        var senzaProtezione = sblocco("").stato(richiesta);
        assertFalse(senzaProtezione.protezioneAttiva());
        assertTrue(senzaProtezione.sbloccate());
        assertEquals(0, senzaProtezione.secondiRimanenti());
    }

    @Test
    @DisplayName("Un rinnovo concorrente non riapre le impostazioni dopo «Blocca»")
    void bloccoNonAnnullatoDaUnRinnovo() throws Exception {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        sblocco.sblocca(richiesta(sessione));
        var autenticazione = SecurityContextHolder.getContext().getAuthentication();
        ExecutorService esecutore = Executors.newFixedThreadPool(8);
        try {
            for (int giro = 0; giro < 200; giro++) {
                sblocco.sblocca(richiesta(sessione));
                var partenza = new CountDownLatch(1);
                List<Future<Boolean>> rinnovi = new ArrayList<>();
                for (int i = 0; i < 6; i++) {
                    rinnovi.add(esecutore.submit(() -> {
                        SecurityContextHolder.getContext().setAuthentication(autenticazione);
                        partenza.await();
                        return sblocco.consente(richiesta(sessione));
                    }));
                }
                partenza.countDown();
                sblocco.blocca(richiesta(sessione));
                for (var rinnovo : rinnovi) {
                    rinnovo.get();
                }
                assertFalse(sblocco.consente(richiesta(sessione)), "giro " + giro + ": il blocco confermato resta");
            }
        } finally {
            esecutore.shutdownNow();
        }
    }

    private SbloccoImpostazioniBanco sblocco(String password) {
        return new SbloccoImpostazioniBanco(new PasswordImpostazioni(encoder, password), orologio, Duration.ofMinutes(15));
    }

    private static MockHttpServletRequest richiesta(MockHttpSession sessione) {
        var richiesta = new MockHttpServletRequest();
        richiesta.setSession(sessione);
        return richiesta;
    }

    private static void accediCome(String account) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                account, null, List.of(new SimpleGrantedAuthority("ROLE_BANCO"))));
    }

    private static final class OrologioMobile extends Clock {
        private Instant adesso;

        OrologioMobile(Instant adesso) {
            this.adesso = adesso;
        }

        void avanza(Duration durata) {
            adesso = adesso.plus(durata);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zona) {
            return this;
        }

        @Override
        public Instant instant() {
            return adesso;
        }
    }
}
