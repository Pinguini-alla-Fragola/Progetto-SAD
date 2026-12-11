package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta.Soggetti;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Unica regola per azione e attore (#28): i servizi non ne tengono copie. */
@Tag("unit")
@DisplayName("Regole di accesso per azione e attore")
class RegoleAccessoRichiestaTest {

    private static final UUID TITOLARE = UUID.randomUUID();
    private static final UUID EROGATORE = UUID.randomUUID();
    private static final Soggetti ASSEGNATA = new Soggetti(TITOLARE, EROGATORE);
    private static final Soggetti NON_ASSEGNATA = new Soggetti(TITOLARE, null);

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final IdentitaAutenticata OPT_TITOLARE = new IdentitaAutenticata(TITOLARE, RuoloUtente.OPT);
    private static final IdentitaAutenticata OPT_ESTRANEA = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
    private static final IdentitaAutenticata OPERATORE_ASSEGNATO =
            new IdentitaAutenticata(EROGATORE, RuoloUtente.OPERATORE);

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = AzioneRichiesta.class, names = "ANNULLA", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("I comandi di coordinamento sono del solo Banco e il ruolo basta a deciderli")
    void coordinamentoRiservatoAlBanco(AzioneRichiesta azione) {
        assertThat(RegoleAccessoRichiesta.consente(azione, BANCO, ASSEGNATA)).as("Banco").isTrue();
        assertThat(RegoleAccessoRichiesta.consente(azione, OPT_TITOLARE, ASSEGNATA)).as("OPT titolare").isFalse();
        assertThat(RegoleAccessoRichiesta.consente(azione, OPERATORE_ASSEGNATO, ASSEGNATA))
                .as("erogatore assegnato").isFalse();
        assertThatNoException().isThrownBy(() -> RegoleAccessoRichiesta.richiediRuolo(azione, BANCO));
        assertThatThrownBy(() -> RegoleAccessoRichiesta.richiediRuolo(azione, OPT_TITOLARE))
                .isInstanceOf(SecurityException.class);
    }

    @ParameterizedTest(name = "{0}: {3}")
    @MethodSource("annullamento")
    @DisplayName("Annullano il Banco, la OPT titolare e l'erogatore assegnato")
    void annullamentoAiSoggettiDellaPratica(String caso, IdentitaAutenticata attore, Soggetti soggetti,
            boolean consentito) {
        assertThat(RegoleAccessoRichiesta.consente(AzioneRichiesta.ANNULLA, attore, soggetti)).isEqualTo(consentito);
    }

    static Stream<Arguments> annullamento() {
        return Stream.of(
                Arguments.of("Banco", BANCO, ASSEGNATA, true),
                Arguments.of("OPT titolare", OPT_TITOLARE, ASSEGNATA, true),
                Arguments.of("erogatore assegnato", OPERATORE_ASSEGNATO, ASSEGNATA, true),
                Arguments.of("OPT estranea", OPT_ESTRANEA, ASSEGNATA, false),
                // prima dell'assegnazione la relazione erogatore non concede nulla
                Arguments.of("erogatore prima dell'assegnazione", OPERATORE_ASSEGNATO, NON_ASSEGNATA, false));
    }

    @Test
    @DisplayName("Chi non può annullare riceve un rifiuto di sicurezza")
    void annullamentoRifiutatoAllEstranea() {
        assertThatThrownBy(() -> RegoleAccessoRichiesta.richiedi(AzioneRichiesta.ANNULLA, OPT_ESTRANEA, ASSEGNATA))
                .isInstanceOf(SecurityException.class);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(AzioneRichiesta.class)
    @DisplayName("Un'identità incompleta non può nulla")
    void identitaIncompleta(AzioneRichiesta azione) {
        assertThat(RegoleAccessoRichiesta.consente(azione, null, ASSEGNATA)).as("identità assente").isFalse();
        assertThat(RegoleAccessoRichiesta.consente(azione, new IdentitaAutenticata(null, RuoloUtente.BANCO), ASSEGNATA))
                .as("senza id").isFalse();
        assertThat(RegoleAccessoRichiesta.consente(azione, new IdentitaAutenticata(TITOLARE, null), ASSEGNATA))
                .as("senza ruolo").isFalse();
        assertThatThrownBy(() -> RegoleAccessoRichiesta.richiediRuolo(azione, null))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("Il contatto si consulta dal suo destinatario")
    void destinatarioDelContatto() {
        assertThatNoException().isThrownBy(
                () -> RegoleAccessoRichiesta.verificaDestinatarioContatto(OPERATORE_ASSEGNATO, EROGATORE));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nonDestinatari")
    @DisplayName("Il contatto non si consulta da chi non ne è il destinatario")
    void nonDestinatarioDelContatto(String caso, IdentitaAutenticata attore) {
        assertThatThrownBy(() -> RegoleAccessoRichiesta.verificaDestinatarioContatto(attore, EROGATORE))
                .isInstanceOf(SecurityException.class);
    }

    static Stream<Arguments> nonDestinatari() {
        return Stream.of(Arguments.of("OPT estranea", OPT_ESTRANEA), Arguments.of("identità assente", null));
    }

    @ParameterizedTest(name = "{0}: {2}")
    @MethodSource("consultazione")
    @DisplayName("Consultano l'erogatore assegnato, non una OPT estranea")
    void consultazione(String caso, IdentitaAutenticata attore, boolean consentito) {
        assertThat(RegoleAccessoRichiesta.puoConsultare(attore, ASSEGNATA)).isEqualTo(consentito);
    }

    static Stream<Arguments> consultazione() {
        return Stream.of(Arguments.of("erogatore assegnato", OPERATORE_ASSEGNATO, true),
                Arguments.of("OPT estranea", OPT_ESTRANEA, false));
    }

    @ParameterizedTest(name = "{0}: {2}")
    @MethodSource("datiDelTitolare")
    @DisplayName("I dati del titolare li vedono Banco e OPT titolare, non l'erogatore")
    void datiDelTitolare(String caso, IdentitaAutenticata attore, boolean consentito) {
        assertThat(RegoleAccessoRichiesta.vedeDatiDelTitolare(attore, ASSEGNATA)).isEqualTo(consentito);
    }

    static Stream<Arguments> datiDelTitolare() {
        return Stream.of(Arguments.of("Banco", BANCO, true), Arguments.of("OPT titolare", OPT_TITOLARE, true),
                Arguments.of("erogatore assegnato", OPERATORE_ASSEGNATO, false));
    }
}
