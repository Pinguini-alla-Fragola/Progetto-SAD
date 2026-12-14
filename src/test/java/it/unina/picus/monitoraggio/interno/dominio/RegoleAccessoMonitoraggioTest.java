package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * #363-#366 · Chi compila, chi legge e chi rettifica una scheda trimestrale. L'identità incompleta non ha mai accesso,
 * il Banco legge ma non compila, e una scheda la rettifica solo chi l'ha inviata.
 */
@Tag("unit")
@DisplayName("Regole di accesso alle schede trimestrali")
class RegoleAccessoMonitoraggioTest {

    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID ALTRO = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(ACCOUNT, RuoloUtente.BANCO);
    private static final IdentitaAutenticata OPERATORE = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPERATORE);
    private static final IdentitaAutenticata OPT = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT);

    private static final String SOLO_COMPILATORI = "Operazione riservata a operatori e OPT";
    private static final String SOLO_BANCO = "Operazione riservata al Banco";
    private static final String SCHEDA_NEGATA = "Accesso negato alla scheda";
    private static final String SOLO_TITOLARE = "Solo chi ha inviato la scheda può rettificarla";

    static Stream<IdentitaAutenticata> incomplete() {
        return Stream.of(new IdentitaAutenticata(null, RuoloUtente.OPERATORE), new IdentitaAutenticata(ACCOUNT, null),
                null);
    }

    // ------------------------------------------------------------------ compilazione

    static Stream<Arguments> compilatori() {
        return Stream.of(Arguments.of(OPERATORE, TipoScheda.OPERATORE), Arguments.of(OPT, TipoScheda.OPT));
    }

    @ParameterizedTest(name = "{0} compila la scheda {1}")
    @MethodSource("compilatori")
    @DisplayName("Operatori e OPT compilano ciascuno il proprio tipo di scheda")
    void compilatore(IdentitaAutenticata attore, TipoScheda tipo) {
        assertThat(RegoleAccessoMonitoraggio.verificaCompilatore(attore)).isEqualTo(tipo);
    }

    static Stream<IdentitaAutenticata> nonCompilatori() {
        return Stream.concat(Stream.of(BANCO), incomplete());
    }

    @ParameterizedTest(name = "{0} non compila")
    @MethodSource("nonCompilatori")
    @DisplayName("Il Banco e le identità incomplete non compilano schede")
    void nonCompilatore(IdentitaAutenticata attore) {
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaCompilatore(attore))
                .isInstanceOf(SecurityException.class).hasMessage(SOLO_COMPILATORI);
    }

    // ------------------------------------------------------------------ Banco

    @Test
    @DisplayName("Riepilogo, download del trimestre e regole delle rettifiche sono consentiti al Banco")
    void banco() {
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaBanco(BANCO)).doesNotThrowAnyException();
    }

    static Stream<IdentitaAutenticata> nonBanco() {
        return Stream.of(OPERATORE, OPT, new IdentitaAutenticata(null, RuoloUtente.BANCO), null);
    }

    @ParameterizedTest(name = "{0}: diniego")
    @MethodSource("nonBanco")
    @DisplayName("Riepilogo, download del trimestre e regole delle rettifiche sono riservati al Banco")
    void soloIlBanco(IdentitaAutenticata attore) {
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaBanco(attore))
                .isInstanceOf(SecurityException.class).hasMessage(SOLO_BANCO);
    }

    // ------------------------------------------------------------------ consultazione

    static Stream<Arguments> consultazioniAmmesse() {
        return Stream.of(Arguments.of(BANCO, ALTRO), Arguments.of(BANCO, null), Arguments.of(OPERATORE, ACCOUNT),
                Arguments.of(OPT, ACCOUNT));
    }

    @ParameterizedTest(name = "{0} legge la scheda di {1}")
    @MethodSource("consultazioniAmmesse")
    @DisplayName("Una scheda la leggono il Banco e il titolare")
    void consultazione(IdentitaAutenticata attore, UUID autore) {
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaConsultazione(attore, autore))
                .doesNotThrowAnyException();
    }

    static Stream<Arguments> consultazioniNegate() {
        return Stream.concat(Stream.of(Arguments.of(OPT, ALTRO), Arguments.of(OPERATORE, null)),
                incomplete().map(attore -> Arguments.of(attore, ACCOUNT)));
    }

    @ParameterizedTest(name = "{0} non legge la scheda di {1}")
    @MethodSource("consultazioniNegate")
    @DisplayName("Un altro account non legge la scheda, anche se non esiste; un'identità incompleta mai")
    void consultazioneNegata(IdentitaAutenticata attore, UUID autore) {
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaConsultazione(attore, autore))
                .isInstanceOf(SecurityException.class).hasMessage(SCHEDA_NEGATA);
    }

    // ------------------------------------------------------------------ rettifica

    static Stream<IdentitaAutenticata> titolari() {
        return Stream.of(OPERATORE, OPT);
    }

    @ParameterizedTest(name = "{0} rettifica la propria scheda")
    @MethodSource("titolari")
    @DisplayName("Il titolare rettifica la propria scheda")
    void rettifica(IdentitaAutenticata attore) {
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaRettifica(attore, ACCOUNT)).doesNotThrowAnyException();
    }

    static Stream<Arguments> rettificheNegate() {
        return Stream.of(Arguments.of(OPERATORE, ALTRO), Arguments.of(OPERATORE, null), Arguments.of(BANCO, ACCOUNT),
                Arguments.of(null, ACCOUNT));
    }

    @ParameterizedTest(name = "{0} non rettifica la scheda di {1}")
    @MethodSource("rettificheNegate")
    @DisplayName("Rettifica solo il titolare: il Banco no, e una scheda inesistente dà lo stesso rifiuto")
    void rettificaNegata(IdentitaAutenticata attore, UUID autore) {
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaRettifica(attore, autore))
                .isInstanceOf(SecurityException.class).hasMessage(SOLO_TITOLARE);
    }
}
