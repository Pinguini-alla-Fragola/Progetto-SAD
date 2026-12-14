package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;

@Tag("unit")
@DisplayName("Preferenze di una proposta: scritte, da oscurare, oscurate")
class PreferenzePropostaTest {

    private static final Instant ORA = Instant.parse("2030-03-01T09:00:00Z");
    private static final Instant DATA = Instant.parse("2030-03-14T09:30:00Z");
    private static final UnaryOperator<String> PERSONA = testo -> testo.replace("Al Bo", "[Persona 1]");

    private static String registrate(PreferenzeProposta preferenze, Map<String, String> errori) {
        preferenze.controlla(errori);
        return preferenze.daRegistrare();
    }

    @Test
    @DisplayName("Oscurate si registrano con i segnaposto, senza controlli sugli identificativi")
    void oscurateConSegnaposto() {
        var oscurate = PreferenzeProposta.oscurate("  Citofonare ad Al Bo  ", PERSONA);
        Map<String, String> errori = new LinkedHashMap<>();

        assertThat(registrate(oscurate, errori)).isEqualTo("Citofonare ad [Persona 1]");
        assertThat(errori).isEmpty();
    }

    @Test
    @DisplayName("Oscurate possono superare i 500 caratteri: il limite vale per il testo scritto")
    void segnapostoOltreIlLimite() {
        var oscurate = PreferenzeProposta.oscurate("x".repeat(495) + "Al Bo", PERSONA);
        Map<String, String> errori = new LinkedHashMap<>();

        assertThat(registrate(oscurate, errori)).hasSize(506).endsWith("[Persona 1]");
        assertThat(errori).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Mattina\u0007", "Pomeriggio \ud800"})
    @DisplayName("Un testo non semplice è rifiutato prima dell'oscuramento")
    void formaNonValidaSenzaOscuramento(String scritte) {
        var chiamate = new AtomicInteger();

        assertThatThrownBy(() -> PreferenzeProposta.oscurate(scritte, testo -> {
            chiamate.incrementAndGet();
            return testo;
        })).isInstanceOf(DatiRichiestaNonValidiException.class);
        assertThat(chiamate).hasValue(0);
    }

    @Test
    @DisplayName("Oltre 500 caratteri scritti il rifiuto arriva prima dell'oscuramento")
    void troppoLungheSenzaOscuramento() {
        var chiamate = new AtomicInteger();

        assertThatThrownBy(() -> PreferenzeProposta.oscurate("y".repeat(501), testo -> {
            chiamate.incrementAndGet();
            return testo;
        })).isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                e -> assertThat(e.campi()).containsOnlyKeys("preferenze"));
        assertThat(chiamate).hasValue(0);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\n"})
    @DisplayName("Vuote restano vuote: niente oscuramento e niente da registrare")
    void vuote(String preferenze) {
        var chiamate = new AtomicInteger();
        var oscurate = PreferenzeProposta.oscurate(preferenze, testo -> {
            chiamate.incrementAndGet();
            return testo;
        });

        assertThat(oscurate.vuote()).isTrue();
        assertThat(PreferenzeProposta.scritte(preferenze).vuote()).isTrue();
        assertThat(registrate(oscurate, new LinkedHashMap<>())).isNull();
        assertThat(chiamate).hasValue(0);
    }

    @Test
    @DisplayName("Scritte senza oscuramento restano senza identificativi delle persone assistite")
    void scritteSenzaIdentificativi() {
        Map<String, String> errori = new LinkedHashMap<>();

        registrate(PreferenzeProposta.scritte("Chiamare il 333 123 4567"), errori);

        assertThat(errori).containsOnlyKeys("preferenze")
                .extractingByKey("preferenze").asString().startsWith("Togli email, telefoni, codici fiscali e IBAN");
    }

    @Test
    @DisplayName("Da oscurare se ne controlla solo la forma: gli identificativi diventeranno segnaposto")
    void daOscurareSoloForma() {
        Map<String, String> errori = new LinkedHashMap<>();

        assertThat(registrate(PreferenzeProposta.daOscurare(" Chiamare il 333 123 4567 "), errori))
                .isEqualTo("Chiamare il 333 123 4567");
        assertThat(errori).isEmpty();

        registrate(PreferenzeProposta.daOscurare("z".repeat(501)), errori);
        assertThat(errori).containsOnlyKeys("preferenze");
    }

    @Test
    @DisplayName("La proposta valida registra le preferenze oscurate insieme agli altri campi")
    void validazioneConPreferenzeOscurate() {
        var proposta = new NuovaProposta(0, Modalita.IN_PRESENZA, DATA, "Sede", "Citofonare ad Al Bo, 333 123 4567");
        var oscurate = PreferenzeProposta.oscurate(proposta.preferenze(),
                testo -> "Citofonare ad [Persona 1], [Telefono 1]");

        assertThat(ValidazioneProposta.valida(proposta, oscurate, Modalita.IN_PRESENZA, ORA).preferenze())
                .isEqualTo("Citofonare ad [Persona 1], [Telefono 1]");
    }

    @Test
    @DisplayName("Gli errori degli altri campi arrivano insieme a quello delle preferenze da oscurare")
    void erroriInsiemeConPreferenzeDaOscurare() {
        var proposta = new NuovaProposta(0, Modalita.IN_PRESENZA, ORA.minusSeconds(60), " ", "a".repeat(501));

        assertThatThrownBy(() -> ValidazioneProposta.valida(proposta,
                PreferenzeProposta.daOscurare(proposta.preferenze()), Modalita.IN_PRESENZA, ORA))
                .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                        e -> assertThat(e.campi()).containsOnlyKeys("dataOra", "luogo", "preferenze"));
    }

    @Test
    @DisplayName("Il testo non compare nella rappresentazione")
    void toStringSenzaTesto() {
        assertThat(PreferenzeProposta.scritte("Mario Rossi")).hasToString("PreferenzeProposta[scritte]");
        assertThat(PreferenzeProposta.daOscurare("Mario Rossi")).hasToString("PreferenzeProposta[da oscurare]");
        assertThat(PreferenzeProposta.oscurate("Al Bo", PERSONA)).hasToString("PreferenzeProposta[oscurate]");
        assertThat(PreferenzeProposta.scritte(" ")).hasToString("PreferenzeProposta[assenti]");
    }
}
