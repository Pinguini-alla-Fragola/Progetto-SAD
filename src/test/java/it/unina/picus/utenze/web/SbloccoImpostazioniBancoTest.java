package it.unina.picus.utenze.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import it.unina.picus.shared.SbloccoImpostazioni;

@DisplayName("Sblocco delle impostazioni del Banco a ogni apertura")
class SbloccoImpostazioniBancoTest {

    private static final String PASSWORD = "impostazioni-di-prova-42";
    /** Quanto «blocca» lascia correre lo sblocco concorrente tra il confronto della chiave e la rimozione. */
    private static final long ATTESA_SBLOCCO_CONCORRENTE_MS = 200;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @AfterEach
    void pulisci() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Con la protezione spenta per scelta e senza password tutto è consentito, anche senza chiave")
    void senzaPassword() {
        var sblocco = sblocco("");
        accediCome("banco-1");
        assertFalse(sblocco.protezioneAttiva());
        assertTrue(sblocco.consente(new MockHttpServletRequest()));
        var stato = sblocco.stato(new MockHttpServletRequest());
        assertFalse(stato.protezioneAttiva());
        assertTrue(stato.sbloccate());
    }

    @Test
    @DisplayName("Con la password configurata una sessione senza sblocco è bloccata")
    void bloccataAllInizio() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var richiesta = richiesta(new MockHttpSession(), null);
        assertTrue(sblocco.protezioneAttiva());
        assertFalse(sblocco.consente(richiesta));
        var stato = sblocco.stato(richiesta);
        assertTrue(stato.protezioneAttiva());
        assertFalse(stato.sbloccate());
        assertFalse(stato.passkey(), "senza ConfermaPasskey nessun account ha passkey");
    }

    @Test
    @DisplayName("Lo sblocco vale solo per le richieste che portano la sua chiave")
    void soloConLaChiave() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();

        assertEquals(SbloccoImpostazioniBanco.LUNGHEZZA_CHIAVE, chiave.length());
        assertTrue(chiave.matches("[A-Za-z0-9_-]+"), "Base64 URL senza riempimento");
        assertTrue(sblocco.consente(richiesta(sessione, chiave)));
        assertTrue(sblocco.stato(richiesta(sessione, chiave)).sbloccate());
        assertFalse(sblocco.consente(richiesta(sessione, null)), "la stessa sessione, ricaricando la pagina");
        assertFalse(sblocco.stato(richiesta(sessione, null)).sbloccate());
        assertFalse(sblocco.consente(richiesta(sessione, altraChiave(chiave))), "chiave della stessa lunghezza");
        assertFalse(sblocco.consente(richiesta(sessione, chiave + "x")), "intestazione più lunga di una chiave");
        assertFalse(sblocco.consente(richiesta(sessione, "")));
    }

    @Test
    @DisplayName("Lo sblocco vale per la sessione che l'ha ottenuto: la chiave non apre un'altra sessione")
    void legatoAllaSessione() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        String chiave = sblocco.sblocca(richiesta(new MockHttpSession(), null)).chiave();
        assertFalse(sblocco.consente(richiesta(new MockHttpSession(), chiave)));
        assertFalse(sblocco.consente(richiestaSenzaSessione(chiave)));
    }

    @Test
    @DisplayName("Ogni sblocco ha una chiave nuova e sostituisce quella precedente")
    void nuovoSbloccoSostituisce() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String prima = sblocco.sblocca(richiesta(sessione, null)).chiave();
        String seconda = sblocco.sblocca(richiesta(sessione, null)).chiave();

        assertNotEquals(prima, seconda);
        assertFalse(sblocco.consente(richiesta(sessione, prima)), "la scheda che aveva la prima chiave si richiude");
        assertTrue(sblocco.consente(richiesta(sessione, seconda)));
    }

    @Test
    @DisplayName("Lo sblocco vale solo per l'account che l'ha ottenuto")
    void legatoAllAccount() {
        var sblocco = sblocco(PASSWORD);
        var sessione = new MockHttpSession();
        accediCome("banco-1");
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();
        accediCome("banco-2");
        assertFalse(sblocco.consente(richiesta(sessione, chiave)));
    }

    @Test
    @DisplayName("Lo sblocco cambia l'identificativo della sessione e ne conserva solo l'impronta della chiave")
    void nuovoIdentificativoESoloImpronta() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String prima = sessione.getId();
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();

        assertNotEquals(prima, sessione.getId());
        var conservato = assertInstanceOf(SbloccoImpostazioniBanco.Sblocco.class,
                sessione.getAttribute(SbloccoImpostazioniBanco.ATTRIBUTO));
        assertEquals("banco-1", conservato.account());
        assertNotEquals(chiave, conservato.impronta());
        assertFalse(conservato.toString().contains(chiave));
        for (String nome : Collections.list(sessione.getAttributeNames())) {
            assertFalse(String.valueOf(sessione.getAttribute(nome)).contains(chiave), "attributo " + nome);
        }
    }

    @Test
    @DisplayName("La chiave non compare nella rappresentazione testuale della risposta")
    void chiaveNascostaNeiLog() {
        var chiave = new SbloccoImpostazioniBanco.ChiaveSblocco("segreta-segreta");
        assertFalse(chiave.toString().contains("segreta"));
    }

    @Test
    @DisplayName("«Blocca» con la chiave in corso richiude; con una chiave già sostituita non tocca lo sblocco in corso")
    void bloccaConLaChiave() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String vecchia = sblocco.sblocca(richiesta(sessione, null)).chiave();
        String attuale = sblocco.sblocca(richiesta(sessione, null)).chiave();

        sblocco.blocca(richiesta(sessione, vecchia));
        sblocco.blocca(richiesta(sessione, null));
        assertTrue(sblocco.consente(richiesta(sessione, attuale)), "l'uscita di un'altra scheda non chiude questa");

        sblocco.blocca(richiesta(sessione, attuale));
        assertFalse(sblocco.consente(richiesta(sessione, attuale)));
        assertNull(sessione.getAttribute(SbloccoImpostazioniBanco.ATTRIBUTO));
    }

    @Test
    @DisplayName("«Blocca» con la chiave vecchia non toglie lo sblocco che arriva tra il confronto e la rimozione")
    void bloccaAtomicoRispettoAlNuovoSblocco() throws InterruptedException {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var autenticazione = SecurityContextHolder.getContext().getAuthentication();
        var sessione = new SessioneConSbloccoConcorrente();
        String vecchia = sblocco.sblocca(richiesta(sessione, null)).chiave();
        var nuova = new AtomicReference<String>();
        // Appena «blocca» ha letto lo sblocco con la chiave vecchia, un'altra scheda sblocca di nuovo.
        sessione.allaLettura = () -> new Thread(() -> {
            SecurityContextHolder.getContext().setAuthentication(autenticazione);
            try {
                nuova.set(sblocco.sblocca(richiesta(sessione, null)).chiave());
            } finally {
                SecurityContextHolder.clearContext();
            }
        });

        sblocco.blocca(richiesta(sessione, vecchia));
        sessione.concorrente.join(5_000);

        assertFalse(sessione.concorrente.isAlive());
        assertTrue(sblocco.consente(richiesta(sessione, nuova.get())), "lo sblocco dell'altra scheda resta");
        assertFalse(sblocco.consente(richiesta(sessione, vecchia)));
    }

    @Test
    @DisplayName("Senza autenticazione nessuno sblocco è consentito né si può ottenere")
    void senzaAutenticazione() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();
        SecurityContextHolder.clearContext();

        assertFalse(sblocco.consente(richiesta(sessione, chiave)));
        assertThrows(IllegalStateException.class, () -> sblocco.sblocca(richiesta(new MockHttpSession(), null)));
    }

    /**
     * Sessione che, alla prima lettura dello sblocco, fa partire uno sblocco concorrente e gli lascia il tempo di finire
     * prima di restituire quello che ha letto: senza un mutex comune, «blocca» confronterebbe lo sblocco vecchio e poi
     * toglierebbe quello nuovo.
     */
    private static final class SessioneConSbloccoConcorrente extends MockHttpSession {

        private Supplier<Thread> allaLettura;
        private Thread concorrente;

        @Override
        public Object getAttribute(String nome) {
            Object valore = super.getAttribute(nome);
            if (SbloccoImpostazioniBanco.ATTRIBUTO.equals(nome) && allaLettura != null && concorrente == null) {
                concorrente = allaLettura.get();
                concorrente.start();
                try {
                    concorrente.join(ATTESA_SBLOCCO_CONCORRENTE_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
            return valore;
        }
    }

    private SbloccoImpostazioniBanco sblocco(String password) {
        return new SbloccoImpostazioniBanco(impostazioni(password));
    }

    /** Una chiave diversa con la stessa lunghezza: cambia solo il primo carattere. */
    private static String altraChiave(String chiave) {
        return (chiave.charAt(0) == 'A' ? "B" : "A") + chiave.substring(1);
    }

    private static MockHttpServletRequest richiesta(MockHttpSession sessione, String chiave) {
        var richiesta = richiestaSenzaSessione(chiave);
        richiesta.setSession(sessione);
        return richiesta;
    }

    private static MockHttpServletRequest richiestaSenzaSessione(String chiave) {
        var richiesta = new MockHttpServletRequest();
        if (chiave != null) {
            richiesta.addHeader(SbloccoImpostazioni.INTESTAZIONE, chiave);
        }
        return richiesta;
    }

    private static void accediCome(String account) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                account, null, List.of(new SimpleGrantedAuthority("ROLE_BANCO"))));
    }

    /** Senza password la protezione è spenta per scelta esplicita, come nei profili demo e mailpit. */
    private PasswordImpostazioni impostazioni(String password) {
        return new PasswordImpostazioni(encoder, password, password.isEmpty() ? "spenta" : "attiva");
    }
}
