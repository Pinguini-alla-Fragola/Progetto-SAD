package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;

/** Regole dell'anagrafica OPT condivise da registrazione manuale e importazione. */
@Tag("unit")
@DisplayName("Validazione dell'anagrafica OPT")
class ValidazioneAnagraficaOptTest {

    @Test
    @DisplayName("Spazi esterni tolti, codice struttura in maiuscolo, comune ed email in minuscolo")
    void normalizza() {
        DatiOpt dati = ValidazioneAnagraficaOpt.valida(new ComandoRegistrazioneOpt(
                "  opt-1 ", " Ente di prova ", " NAPOLI ", " Ente@Picus.Test "));

        assertThat(dati).isEqualTo(new DatiOpt("OPT-1", "Ente di prova", "napoli", "ente@picus.test"));
    }

    private static final String EMAIL = "ente@picus.test";
    private static final String CODICE_MASSIMO = "c".repeat(ValidazioneAnagraficaOpt.LUNGHEZZA_MAX_CODICE_STRUTTURA);
    private static final String NOME_MASSIMO = "n".repeat(ValidazioneAnagraficaOpt.LUNGHEZZA_MAX_NOME);
    private static final String COMUNE_MASSIMO = "m".repeat(ValidazioneAnagraficaOpt.LUNGHEZZA_MAX_COMUNE_CODICE);

    static Stream<Arguments> campiMancanti() {
        return Stream.of(
                Arguments.of(comando(null, null, null, null), "codiceStruttura", "Il codice struttura è obbligatorio."),
                Arguments.of(comando("OPT-1", " ", null, null), "nome", "Il nome della OPT è obbligatorio."),
                Arguments.of(comando("OPT-1", "Ente", "", null), "comune", "Il comune è obbligatorio."),
                Arguments.of(comando("OPT-1", "Ente", "napoli", null), "email",
                        "Inserisci un indirizzo email valido."));
    }

    @ParameterizedTest(name = "manca {1}")
    @MethodSource("campiMancanti")
    @DisplayName("Il primo campo mancante nell'ordine del modulo ferma la lettura")
    void primoCampoMancante(ComandoRegistrazioneOpt comando, String campo, String messaggio) {
        assertErrore(comando, campo, messaggio);
    }

    @Test
    @DisplayName("Le lunghezze massime valgono sul testo ripulito")
    void lunghezzaMassimaSulTestoRipulito() {
        DatiOpt dati = ValidazioneAnagraficaOpt.valida(
                comando(" " + CODICE_MASSIMO + " ", NOME_MASSIMO, COMUNE_MASSIMO, EMAIL));

        assertThat(dati.codiceStruttura()).isEqualTo(CODICE_MASSIMO.toUpperCase());
    }

    static Stream<Arguments> campiTroppoLunghi() {
        return Stream.of(
                Arguments.of(comando(CODICE_MASSIMO + "c", NOME_MASSIMO, COMUNE_MASSIMO, EMAIL), "codiceStruttura",
                        "Il codice struttura non può superare 30 caratteri."),
                Arguments.of(comando(CODICE_MASSIMO, NOME_MASSIMO + "n", COMUNE_MASSIMO, EMAIL), "nome",
                        "Il nome della OPT non può superare 200 caratteri."),
                Arguments.of(comando(CODICE_MASSIMO, NOME_MASSIMO, COMUNE_MASSIMO + "m", EMAIL), "comune",
                        "Il codice del comune non può superare 50 caratteri."));
    }

    @ParameterizedTest(name = "{1} troppo lungo")
    @MethodSource("campiTroppoLunghi")
    @DisplayName("Oltre la lunghezza massima il campo è rifiutato")
    void lunghezzeMassime(ComandoRegistrazioneOpt comando, String campo, String messaggio) {
        assertErrore(comando, campo, messaggio);
    }

    static Stream<Arguments> caratteriDiControllo() {
        return Stream.of(
                Arguments.of("NUL nel codice", comando("OPT\u00001", "Ente", "napoli", EMAIL), "codiceStruttura"),
                Arguments.of("NUL nel nome", comando("OPT-1", "Ente\u0000sporco", "napoli", EMAIL), "nome"),
                Arguments.of("a capo nel nome", comando("OPT-1", "Ente\nsu due righe", "napoli", EMAIL), "nome"),
                Arguments.of("ESC nel comune", comando("OPT-1", "Ente", "nap\u001Boli", EMAIL), "comune"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("caratteriDiControllo")
    @DisplayName("Caratteri di controllo rifiutati sul campo, come per gli Operatori")
    void caratteriDiControllo(String caso, ComandoRegistrazioneOpt comando, String campo) {
        assertErrore(comando, campo, ValidazioneAnagraficaOpt.CARATTERI_NON_AMMESSI);
    }

    @ParameterizedTest(name = "rifiutata: {0}")
    @ValueSource(strings = {"senza-chiocciola", "a@b", "a@@picus.test", "Nome <ente@picus.test>"})
    @DisplayName("Un'email senza il formato di un singolo indirizzo è rifiutata")
    void emailNonValida(String email) {
        assertThatThrownBy(() -> ValidazioneAnagraficaOpt.valida(
                comando("OPT-1", "Ente", "napoli", email)))
                .isInstanceOfSatisfying(DatiOptNonValidiException.class,
                        ex -> assertThat(ex.getCampo()).isEqualTo("email"));
    }

    private static ComandoRegistrazioneOpt comando(String codice, String nome, String comune, String email) {
        return new ComandoRegistrazioneOpt(codice, nome, comune, email);
    }

    private static void assertErrore(ComandoRegistrazioneOpt comando, String campo, String messaggio) {
        assertThatThrownBy(() -> ValidazioneAnagraficaOpt.valida(comando))
                .isInstanceOfSatisfying(DatiOptNonValidiException.class, ex -> assertThat(ex)
                        .extracting(DatiOptNonValidiException::getCampo, DatiOptNonValidiException::getMessage)
                        .containsExactly(campo, messaggio));
    }
}
