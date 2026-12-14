package it.unina.picus.registro.web;

import static it.unina.picus.registro.web.AutenticazioniDiProva.anonimo;
import static it.unina.picus.registro.web.AutenticazioniDiProva.utente;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.registro.web.PercorsiTracciati.ComandoRiconosciuto;
import it.unina.picus.shared.operazioni.GruppoOperazioni;
import it.unina.picus.shared.operazioni.OperazioneTracciata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sulla decisione di annotare un comando concluso (story #373, criteri 1, 2 e 3).
 *
 * Tabella decisionale: tipo di tracciamento (con sessione, anche senza sessione, accesso) x autenticazione prima
 * della richiesta (assente, anonima, utente) x autenticazione dopo (la stessa, una nuova, nessuna) x stato HTTP.
 * Per l'accesso si verifica che un tentativo fallito non riporti mai un account né l'email digitata.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Annotazione di un comando concluso")
class AnnotazioneComandoTest {

    private static final Instant ISTANTE = Instant.parse("2026-12-10T10:30:00Z");
    private static final String IP = "203.0.113.7";
    private static final UUID ACCOUNT = UUID.fromString("5c2e8f10-9a7b-4d3c-8e61-1f0a2b3c4d5e");
    private static final UUID ALTRO_ACCOUNT = UUID.fromString("6d3f9a21-0b8c-4e4d-9f72-2a1b3c4d5e6f");

    private static final OperazioneTracciata REVOCA = OperazioneTracciata.comando(GruppoOperazioni.UTENZE,
        "OPT_REVOCA", "Revoca di un'OPT", HttpMethod.POST, "/api/opt/{id}/revoca");
    private static final OperazioneTracciata RECUPERO = OperazioneTracciata.comando(GruppoOperazioni.ACCESSI,
        "RECUPERO_PASSWORD_RICHIESTA", "Richiesta di recupero della password", HttpMethod.POST,
        "/api/auth/recupera").ancheSenzaSessione();
    private static final OperazioneTracciata ACCESSO = OperazioneTracciata.comando(GruppoOperazioni.ACCESSI,
        "ACCESSO", "Accesso", HttpMethod.POST, "/api/auth/login").accesso();

    private static VoceRegistro voce(OperazioneTracciata operazione, String risorsa, Authentication prima,
                                     Authentication dopo, int stato) {
        return AnnotazioneComando.voce(new ComandoRiconosciuto(operazione, risorsa), prima, dopo, stato, IP, ISTANTE)
            .orElse(null);
    }

    @Nested
    @DisplayName("Comando con sessione")
    class ConSessione {

        @Test
        @DisplayName("Riuscito: voce con account, ruolo, istante, IP, risorsa ed esito riuscito")
        void riuscito() {
            Authentication banco = utente(ACCOUNT, RuoloUtente.BANCO);

            assertThat(voce(REVOCA, "42", banco, banco, 200)).isEqualTo(new VoceRegistro(ISTANTE, "OPT_REVOCA",
                EsitoOperazione.RIUSCITA, ACCOUNT, RuoloUtente.BANCO, IP, "42"));
        }

        @ParameterizedTest(name = "stato {0} -> {1}")
        @CsvSource({"403, NEGATA", "400, NON_VALIDA", "404, NON_VALIDA", "409, CONFLITTO", "500, ERRORE"})
        @DisplayName("Rifiutato o fallito: voce con l'esito corrispondente e l'account di chi ha chiesto")
        void rifiutato(int stato, EsitoOperazione esito) {
            Authentication opt = utente(ACCOUNT, RuoloUtente.OPT);

            assertThat(voce(REVOCA, null, opt, opt, stato))
                .isEqualTo(new VoceRegistro(ISTANTE, "OPT_REVOCA", esito, ACCOUNT, RuoloUtente.OPT, IP, null));
        }

        @Test
        @DisplayName("Senza sessione o da anonimo non si annota: la richiesta è respinta prima")
        void senzaSessione() {
            assertThat(voce(REVOCA, null, null, null, 401)).isNull();
            assertThat(voce(REVOCA, null, anonimo(), anonimo(), 401)).isNull();
        }

        @Test
        @DisplayName("L'account annotato è quello all'arrivo della richiesta, anche se la sessione si chiude")
        void accountDiPrima() {
            assertThat(voce(REVOCA, null, utente(ACCOUNT, RuoloUtente.BANCO), null, 204).accountId())
                .isEqualTo(ACCOUNT);
        }
    }

    @Nested
    @DisplayName("Comando pubblico")
    class AncheSenzaSessione {

        @Test
        @DisplayName("Da anonimo si annota senza account")
        void anonimoAnnotato() {
            assertThat(voce(RECUPERO, null, anonimo(), anonimo(), 204)).isEqualTo(new VoceRegistro(ISTANTE,
                "RECUPERO_PASSWORD_RICHIESTA", EsitoOperazione.RIUSCITA, null, null, IP, null));
        }

        @Test
        @DisplayName("Con una sessione si annota con il suo account, anche se rifiutato")
        void conSessione() {
            Authentication opt = utente(ACCOUNT, RuoloUtente.OPT);

            assertThat(voce(RECUPERO, null, opt, opt, 429)).isEqualTo(new VoceRegistro(ISTANTE,
                "RECUPERO_PASSWORD_RICHIESTA", EsitoOperazione.NEGATA, ACCOUNT, RuoloUtente.OPT, IP, null));
        }

        @Test
        @DisplayName("Senza alcuna autenticazione si annota comunque")
        void senzaAutenticazione() {
            assertThat(voce(RECUPERO, null, null, null, 400).esito()).isEqualTo(EsitoOperazione.NON_VALIDA);
        }
    }

    @Nested
    @DisplayName("Accesso")
    class Accesso {

        @Test
        @DisplayName("Riuscito solo con una nuova autenticazione, che diventa l'account della voce")
        void riuscito() {
            Authentication nuova = utente(ACCOUNT, RuoloUtente.OPERATORE);

            assertThat(voce(ACCESSO, null, anonimo(), nuova, 204)).isEqualTo(new VoceRegistro(ISTANTE, "ACCESSO",
                EsitoOperazione.RIUSCITA, ACCOUNT, RuoloUtente.OPERATORE, IP, null));
        }

        static Stream<Arguments> accessiNonRiusciti() {
            Authentication gia = utente(ACCOUNT, RuoloUtente.BANCO);
            return Stream.of(
                arguments("credenziali errate", anonimo(), anonimo(), 401, EsitoOperazione.NEGATA),
                arguments("troppi tentativi", null, null, 429, EsitoOperazione.NEGATA),
                arguments("form rimandato a /login?error con 302", anonimo(), anonimo(), 302, EsitoOperazione.NEGATA),
                arguments("respinto prima del login, per esempio senza CSRF", gia, gia, 403, EsitoOperazione.NEGATA),
                arguments("stato riuscito ma stessa autenticazione di prima", gia, gia, 200, EsitoOperazione.NEGATA),
                arguments("errore del server", anonimo(), anonimo(), 500, EsitoOperazione.ERRORE));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("accessiNonRiusciti")
        @DisplayName("Senza una nuova autenticazione l'accesso non è riuscito e la voce non ha account né ruolo")
        void nonRiuscito(String caso, Authentication prima, Authentication dopo, int stato, EsitoOperazione esito) {
            assertThat(voce(ACCESSO, null, prima, dopo, stato))
                .isEqualTo(new VoceRegistro(ISTANTE, "ACCESSO", esito, null, null, IP, null));
        }

        @Test
        @DisplayName("Un nuovo accesso da una sessione già aperta annota l'account nuovo")
        void cambioAccount() {
            Authentication prima = utente(ACCOUNT, RuoloUtente.BANCO);
            Authentication dopo = utente(ALTRO_ACCOUNT, RuoloUtente.OPT);

            assertThat(voce(ACCESSO, null, prima, dopo, 204)).isEqualTo(new VoceRegistro(ISTANTE, "ACCESSO",
                EsitoOperazione.RIUSCITA, ALTRO_ACCOUNT, RuoloUtente.OPT, IP, null));
        }
    }
}
