package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import it.unina.picus.shared.SbloccoImpostazioni;

@Tag("unit")
@DisplayName("Sblocco delle impostazioni del Banco a ogni apertura")
class SbloccoImpostazioniBancoTest {

    private static final String PASSWORD = "impostazioni-di-prova-42";
    /** Limite di sicurezza per lo sblocco concorrente: di norma si ferma sul mutex in pochi millisecondi. */
    private static final Duration ATTESA_MASSIMA_CONCORRENTE = Duration.ofSeconds(5);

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
        var stato = sblocco.stato(new MockHttpServletRequest());

        assertSoftly(s -> {
            s.assertThat(sblocco.protezioneAttiva()).as("protezione attiva").isFalse();
            s.assertThat(sblocco.consente(new MockHttpServletRequest())).as("consentito senza chiave").isTrue();
            s.assertThat(stato.protezioneAttiva()).as("protezione attiva nello stato").isFalse();
            s.assertThat(stato.sbloccate()).as("sbloccate nello stato").isTrue();
        });
    }

    @Test
    @DisplayName("Con la password configurata una sessione senza sblocco è bloccata")
    void bloccataAllInizio() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var richiesta = richiesta(new MockHttpSession(), null);
        var stato = sblocco.stato(richiesta);

        assertSoftly(s -> {
            s.assertThat(sblocco.protezioneAttiva()).as("protezione attiva").isTrue();
            s.assertThat(sblocco.consente(richiesta)).as("consentito").isFalse();
            s.assertThat(stato.protezioneAttiva()).as("protezione attiva nello stato").isTrue();
            s.assertThat(stato.sbloccate()).as("sbloccate nello stato").isFalse();
            s.assertThat(stato.passkey()).as("senza ConfermaPasskey nessun account ha passkey").isFalse();
        });
    }

    @Test
    @DisplayName("Lo sblocco vale solo per le richieste che portano la sua chiave")
    void soloConLaChiave() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();

        assertThat(chiave).as("Base64 URL senza riempimento")
                .hasSize(SbloccoImpostazioniBanco.LUNGHEZZA_CHIAVE).matches("[A-Za-z0-9_-]+");
        assertSoftly(s -> {
            s.assertThat(sblocco.consente(richiesta(sessione, chiave))).as("con la chiave").isTrue();
            s.assertThat(sblocco.stato(richiesta(sessione, chiave)).sbloccate()).as("stato con la chiave").isTrue();
            s.assertThat(sblocco.consente(richiesta(sessione, null)))
                    .as("la stessa sessione, ricaricando la pagina").isFalse();
            s.assertThat(sblocco.stato(richiesta(sessione, null)).sbloccate()).as("stato senza la chiave").isFalse();
            s.assertThat(sblocco.consente(richiesta(sessione, altraChiave(chiave))))
                    .as("chiave della stessa lunghezza").isFalse();
            s.assertThat(sblocco.consente(richiesta(sessione, chiave + "x")))
                    .as("intestazione più lunga di una chiave").isFalse();
            s.assertThat(sblocco.consente(richiesta(sessione, ""))).as("intestazione vuota").isFalse();
        });
    }

    @Test
    @DisplayName("Lo sblocco vale per la sessione che l'ha ottenuto: la chiave non apre un'altra sessione")
    void legatoAllaSessione() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        String chiave = sblocco.sblocca(richiesta(new MockHttpSession(), null)).chiave();
        assertThat(sblocco.consente(richiesta(new MockHttpSession(), chiave))).as("un'altra sessione").isFalse();
        assertThat(sblocco.consente(richiestaSenzaSessione(chiave))).as("nessuna sessione").isFalse();
    }

    @Test
    @DisplayName("Ogni sblocco ha una chiave nuova e sostituisce quella precedente")
    void nuovoSbloccoSostituisce() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String prima = sblocco.sblocca(richiesta(sessione, null)).chiave();
        String seconda = sblocco.sblocca(richiesta(sessione, null)).chiave();

        assertThat(seconda).isNotEqualTo(prima);
        assertThat(sblocco.consente(richiesta(sessione, prima)))
                .as("la scheda che aveva la prima chiave si richiude").isFalse();
        assertThat(sblocco.consente(richiesta(sessione, seconda))).as("con la seconda chiave").isTrue();
    }

    @Test
    @DisplayName("Lo sblocco vale solo per l'account che l'ha ottenuto")
    void legatoAllAccount() {
        var sblocco = sblocco(PASSWORD);
        var sessione = new MockHttpSession();
        accediCome("banco-1");
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();
        accediCome("banco-2");

        assertThat(sblocco.consente(richiesta(sessione, chiave))).isFalse();
    }

    @Test
    @DisplayName("Lo sblocco cambia l'identificativo della sessione e ne conserva solo l'impronta della chiave")
    void nuovoIdentificativoESoloImpronta() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String prima = sessione.getId();
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();

        assertThat(sessione.getId()).as("identificativo della sessione").isNotEqualTo(prima);
        assertThat(sessione.getAttribute(SbloccoImpostazioniBanco.ATTRIBUTO))
                .isInstanceOfSatisfying(SbloccoImpostazioniBanco.Sblocco.class, conservato -> {
                    assertThat(conservato.account()).isEqualTo("banco-1");
                    assertThat(conservato.impronta()).as("impronta").isNotEqualTo(chiave);
                    assertThat(conservato.toString()).as("testo dello sblocco").doesNotContain(chiave);
                });
        assertThat(Collections.list(sessione.getAttributeNames())).allSatisfy(nome -> assertThat(
                String.valueOf(sessione.getAttribute(nome))).as("attributo %s", nome).doesNotContain(chiave));
    }

    @Test
    @DisplayName("La chiave non compare nella rappresentazione testuale della risposta")
    void chiaveNascostaNeiLog() {
        var chiave = new SbloccoImpostazioniBanco.ChiaveSblocco("segreta-segreta");

        assertThat(chiave.toString()).doesNotContain("segreta");
    }

    @Test
    @DisplayName("«Blocca» con la chiave in corso richiude; "
            + "con una chiave già sostituita non tocca lo sblocco in corso")
    void bloccaConLaChiave() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String vecchia = sblocco.sblocca(richiesta(sessione, null)).chiave();
        String attuale = sblocco.sblocca(richiesta(sessione, null)).chiave();

        sblocco.blocca(richiesta(sessione, vecchia));
        sblocco.blocca(richiesta(sessione, null));
        assertThat(sblocco.consente(richiesta(sessione, attuale)))
                .as("l'uscita di un'altra scheda non chiude questa").isTrue();

        sblocco.blocca(richiesta(sessione, attuale));
        assertThat(sblocco.consente(richiesta(sessione, attuale))).as("dopo «Blocca» con la chiave in corso").isFalse();
        assertThat(sessione.getAttribute(SbloccoImpostazioniBanco.ATTRIBUTO)).as("sblocco in sessione").isNull();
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
        sessione.concorrente.join(ATTESA_MASSIMA_CONCORRENTE.toMillis());

        assertThat(sessione.concorrente.isAlive()).as("sblocco concorrente terminato").isFalse();
        assertThat(sblocco.consente(richiesta(sessione, nuova.get())))
                .as("lo sblocco dell'altra scheda resta").isTrue();
        assertThat(sblocco.consente(richiesta(sessione, vecchia))).as("con la chiave vecchia").isFalse();
    }

    @Test
    @DisplayName("Senza autenticazione nessuno sblocco è consentito né si può ottenere")
    void senzaAutenticazione() {
        var sblocco = sblocco(PASSWORD);
        accediCome("banco-1");
        var sessione = new MockHttpSession();
        String chiave = sblocco.sblocca(richiesta(sessione, null)).chiave();
        SecurityContextHolder.clearContext();

        assertThat(sblocco.consente(richiesta(sessione, chiave))).as("sblocco già ottenuto").isFalse();
        assertThatIllegalStateException().as("nuovo sblocco")
                .isThrownBy(() -> sblocco.sblocca(richiesta(new MockHttpSession(), null)));
    }

    /**
     * Sessione che, alla prima lettura dello sblocco, fa partire uno sblocco concorrente e attende che finisca o che si
     * fermi in attesa del mutex prima di restituire quello che ha letto: senza un mutex comune, «blocca» confronterebbe
     * lo sblocco vecchio e poi toglierebbe quello nuovo. Si attende lo stato del thread, non un tempo fisso.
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
                attendiFermoOFinito(concorrente);
            }
            return valore;
        }

        /** Lo sblocco è fermo sul mutex della sessione (BLOCKED) oppure ha finito senza attenderlo (TERMINATED). */
        private static void attendiFermoOFinito(Thread thread) {
            long scadenza = System.nanoTime() + ATTESA_MASSIMA_CONCORRENTE.toNanos();
            while (thread.getState() != Thread.State.BLOCKED && thread.getState() != Thread.State.TERMINATED
                    && System.nanoTime() - scadenza < 0) {
                Thread.yield();
            }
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
