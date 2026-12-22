package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;

/* Verifica di {@link AutenticazionePicus} senza Spring e senza database (#25, #104): il provider deve
consultare il limitatore prima delle credenziali, azzerarlo dopo un accesso riuscito e costruire
un'identità di sessione senza credenziali. Oggetti reali ({@link LimitatoreAccessi} con orologio
fisso) e un fake di {@link AutenticazioneUtenze} scritto a mano.*/
@Tag("unit")
@DisplayName("Provider di autenticazione PICUS")
class AutenticazionePicusTest {

    private static final String PASSWORD = "Password-di-prova-1";
    private static final String EMAIL = "opt@picus.test";
    private static final int MAX = LimitatoreAccessi.MAX_FALLIMENTI;
    private static final String SBAGLIATA = "sbagliata";
    /** Email inventate oltre la capienza del limitatore, per spingerlo a dimenticare chiavi. */
    private static final int EMAIL_INVENTATE = ContatoriTentativi.MAX_CHIAVI + 10;

    private UtenzeFinte utenze;
    private AutenticazionePicus provider;

    @BeforeEach
    void prepara() {
        utenze = new UtenzeFinte(PASSWORD);
        Clock fermo = Clock.fixed(Instant.parse("2026-11-17T10:00:00Z"), ZoneOffset.UTC);
        provider = new AutenticazionePicus(utenze, new LimitatoreAccessi(fermo), utenze::registrata);
    }

    // accesso riuscito

    @ParameterizedTest(name = "{0}: identità di sessione con ruolo e senza credenziali")
    @EnumSource(RuoloUtente.class)
    @DisplayName("Accesso riuscito: identità di sessione con ruolo, autorità e dettagli, senza credenziali")
    void accessoRiuscitoCostruisceLIdentitaDiSessione(RuoloUtente ruolo) {
        IdentitaAutenticata attesa = utenze.aggiungi(EMAIL, ruolo);
        var richiesta = UsernamePasswordAuthenticationToken.unauthenticated(EMAIL, PASSWORD);
        richiesta.setDetails("dettagli-della-richiesta");

        Authentication esito = provider.authenticate(richiesta);

        assertThat(esito.isAuthenticated()).as("autenticata").isTrue();
        assertThat(esito.getPrincipal()).isInstanceOfSatisfying(PrincipalePicus.class, principale -> assertThat(
                principale).extracting(PrincipalePicus::accountId, PrincipalePicus::ruolo)
                .containsExactly(attesa.accountId(), ruolo));
        assertThat(autorita(esito)).containsExactly("ROLE_" + ruolo.name());
        assertThat(esito.getCredentials()).as("la password non deve restare nell'autenticazione").isNull();
        assertThat(esito.getDetails()).isEqualTo("dettagli-della-richiesta");
    }

    @Test
    @DisplayName("Password errata: BadCredentialsException")
    void passwordErrata() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);

        assertThatExceptionOfType(BadCredentialsException.class).isThrownBy(() -> accedi(EMAIL, SBAGLIATA));
    }

    @Test
    @DisplayName("Email sconosciuta: BadCredentialsException, come per la password errata")
    void emailSconosciuta() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);

        assertThatExceptionOfType(BadCredentialsException.class)
                .isThrownBy(() -> accedi("sconosciuta@picus.test", PASSWORD));
    }

    @Test
    @DisplayName("Credenziale assente: arriva null al modulo Utenze e l'esito è un errore di credenziali")
    void credenzialeAssente() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);

        assertThatExceptionOfType(BadCredentialsException.class).isThrownBy(
                () -> provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(EMAIL, null)));
        assertThat(utenze.chiamate).as("chiamate al modulo Utenze").isEqualTo(1);
        assertThat(utenze.ultimaPassword).as("password ricevuta dal modulo Utenze").isNull();
    }

    // limite sui tentativi

    @Test
    @DisplayName("Raggiunto il limite, il tentativo successivo è bloccato senza verificare le credenziali")
    void bloccoPrimaDellaVerifica() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);
        soloCredenzialiErrate(tentativi(MAX, n -> () -> accedi(EMAIL, SBAGLIATA)));
        int chiamatePrimaDelBlocco = utenze.chiamate;

        assertThatExceptionOfType(LockedException.class).isThrownBy(() -> accedi(EMAIL, PASSWORD));
        assertThat(utenze.chiamate)
                .as("con il blocco attivo il confronto della password (BCrypt) non deve essere eseguito")
                .isEqualTo(chiamatePrimaDelBlocco);
    }

    @Test
    @DisplayName("Gli errori da un indirizzo non bloccano l'accesso corretto da un altro")
    void bloccoPerIndirizzo() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);
        soloCredenzialiErrate(tentativi(MAX, n -> () -> accediDa("198.51.100.1", EMAIL, SBAGLIATA)));

        assertThatExceptionOfType(LockedException.class).isThrownBy(() -> accediDa("198.51.100.1", EMAIL, PASSWORD));
        assertThat(accediDa("203.0.113.7", EMAIL, PASSWORD).isAuthenticated()).as("da un altro indirizzo").isTrue();
    }

    @Test
    @DisplayName("Il blocco vale anche per un'email inesistente, così non rivela quali account esistono")
    void bloccoAncheSenzaAccount() {
        soloCredenzialiErrate(tentativi(MAX, n -> () -> accedi("nessuno@picus.test", "x")));

        assertThatExceptionOfType(LockedException.class).isThrownBy(() -> accedi("nessuno@picus.test", "x"));
    }

    @Test
    @DisplayName("Un'ondata di email sconosciute non azzera i tentativi falliti di un account esistente")
    void ondataDiEmailSconosciuteNonAzzeraUnAccount() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);
        soloCredenzialiErrate(tentativi(MAX - 1, n -> () -> accedi(EMAIL, SBAGLIATA)));
        soloCredenzialiErrate(tentativi(EMAIL_INVENTATE, n -> () -> accedi("inventata" + n + "@picus.test", "x")));

        assertThatExceptionOfType(BadCredentialsException.class).as("ultimo tentativo ammesso")
                .isThrownBy(() -> accedi(EMAIL, SBAGLIATA));
        assertThatExceptionOfType(LockedException.class).isThrownBy(() -> accedi(EMAIL, PASSWORD));
    }

    @Test
    @DisplayName("L'email è consultata così come è stata digitata, prima della verifica delle credenziali")
    void indirizzarioConsultatoPrimaDellaVerifica() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);

        assertThatExceptionOfType(BadCredentialsException.class)
                .isThrownBy(() -> accedi(" Opt@Picus.Test ", SBAGLIATA));

        assertThat(utenze.consultate).containsExactly(" Opt@Picus.Test ");
    }

    @Test
    @DisplayName("Varianti con spazi e maiuscole della stessa email consumano lo stesso contatore")
    void variantiDellaStessaEmail() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);
        List<String> varianti =
                List.of(EMAIL, " OPT@picus.test", "Opt@Picus.Test ", "opt@PICUS.TEST", "  opt@picus.test  ");
        soloCredenzialiErrate(tentativi(MAX, n -> () -> accedi(varianti.get(n % varianti.size()), SBAGLIATA)));

        assertThatExceptionOfType(LockedException.class).isThrownBy(() -> accedi(EMAIL, PASSWORD));
    }

    @Test
    @DisplayName("Un accesso riuscito azzera il contatore di quell'email")
    void accessoRiuscitoAzzeraIlContatore() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);
        soloCredenzialiErrate(tentativi(MAX - 1, n -> () -> accedi(EMAIL, SBAGLIATA)));
        assertThat(accedi(EMAIL, PASSWORD).isAuthenticated()).as("accesso prima del limite").isTrue();

        List<Throwable> dopoLAzzeramento = tentativi(MAX, n -> () -> accedi(EMAIL, SBAGLIATA));

        assertThat(dopoLAzzeramento).as("tentativi dopo l'azzeramento").allSatisfy(
                errore -> assertThat(errore).isInstanceOf(BadCredentialsException.class));
        assertThatExceptionOfType(LockedException.class).isThrownBy(() -> accedi(EMAIL, PASSWORD));
    }

    @Test
    @DisplayName("Il blocco di un'email non impedisce l'accesso a un'altra")
    void bloccoLimitatoAllEmail() {
        utenze.aggiungi(EMAIL, RuoloUtente.OPT);
        utenze.aggiungi("banco@picus.test", RuoloUtente.BANCO);
        soloCredenzialiErrate(tentativi(MAX, n -> () -> accedi(EMAIL, SBAGLIATA)));
        assertThatExceptionOfType(LockedException.class).isThrownBy(() -> accedi(EMAIL, PASSWORD));

        assertThat(accedi("banco@picus.test", PASSWORD).isAuthenticated()).as("un'altra email").isTrue();
    }

    // tipi di autenticazione gestiti

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("tipiDiAutenticazione")
    @DisplayName("Gestisce solo le richieste con email e password")
    void supportaSoloEmailEPassword(Class<? extends Authentication> tipo, boolean gestito) {
        assertThat(provider.supports(tipo)).isEqualTo(gestito);
    }

    static Stream<Arguments> tipiDiAutenticazione() {
        return Stream.of(
                Arguments.of(UsernamePasswordAuthenticationToken.class, true),
                Arguments.of(AnonymousAuthenticationToken.class, false),
                Arguments.of(TestingAuthenticationToken.class, false));
    }

    // supporto

    private Authentication accediDa(String indirizzo, String email, String password) {
        MockHttpServletRequest http = new MockHttpServletRequest();
        http.setRemoteAddr(indirizzo);
        var richiesta = UsernamePasswordAuthenticationToken.unauthenticated(email, password);
        richiesta.setDetails(new WebAuthenticationDetailsSource().buildDetails(http));
        return provider.authenticate(richiesta);
    }

    private Authentication accedi(String email, String password) {
        return provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(email, password));
    }

    /** Esegue i tentativi uno dopo l'altro e restituisce l'errore di ciascuno, null se è riuscito. */
    private static List<Throwable> tentativi(int quanti, IntFunction<ThrowingCallable> tentativo) {
        return IntStream.range(0, quanti).mapToObj(n -> catchThrowable(tentativo.apply(n))).toList();
    }

    /** Tutti i tentativi sono stati rifiutati per credenziali errate, nessuno per blocco. */
    private static void soloCredenzialiErrate(List<Throwable> errori) {
        assertThat(errori).as("tentativi prima del blocco")
                .allSatisfy(errore -> assertThat(errore).isInstanceOf(BadCredentialsException.class));
    }

    private static List<String> autorita(Authentication autenticazione) {
        return autenticazione.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    /*
    Fake manuale dell'autenticazione del modulo Utenze: una sola password valida, account attivi indicizzati per
    email normalizzata come fa ServizioAutenticazioneUtenze. Conta le chiamate a verificaAccesso.
     */
    private static final class UtenzeFinte implements AutenticazioneUtenze {

        private final String passwordValida;
        private final Map<String, IdentitaAutenticata> attivi = new HashMap<>();
        int chiamate;
        String ultimaPassword;

        UtenzeFinte(String passwordValida) {
            this.passwordValida = passwordValida;
        }

        /** Indirizzi consultati per sapere se appartengono a un account, nell'ordine. */
        final List<String> consultate = new ArrayList<>();

        boolean registrata(String email) {
            consultate.add(email);
            return email != null && attivi.containsKey(normalizza(email));
        }

        IdentitaAutenticata aggiungi(String email, RuoloUtente ruolo) {
            IdentitaAutenticata identita = new IdentitaAutenticata(UUID.randomUUID(), ruolo);
            attivi.put(normalizza(email), identita);
            return identita;
        }

        @Override
        public Optional<AccessoVerificato> verificaAccesso(String email, String password) {
            chiamate++;
            ultimaPassword = password;
            if (email == null || !passwordValida.equals(password)) {
                return Optional.empty();
            }
            return Optional.ofNullable(attivi.get(normalizza(email)))
                    .map(identita -> new AccessoVerificato(identita, 0));
        }

        private static String normalizza(String email) {
            return email.strip().toLowerCase(Locale.ROOT);
        }

        @Override
        public Optional<IdentitaAutenticata> verificaAccountSessione(UUID accountId, long versioneCredenziali) {
            throw new UnsupportedOperationException("non usato dal provider");
        }

        @Override
        public Optional<IdentitaAutenticata> verificaAccountAttivo(UUID accountId) {
            throw new UnsupportedOperationException("non usato dal provider");
        }
    }
}