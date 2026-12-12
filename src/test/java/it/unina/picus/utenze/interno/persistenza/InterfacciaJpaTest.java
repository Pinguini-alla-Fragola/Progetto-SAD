package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/**
 * Tema e aspetto si salvano con il loro codice; un codice tolto dagli elenchi si legge come il predefinito, così un
 * account non smette mai di caricarsi.
 */
@Tag("unit")
@DisplayName("Salvataggio di tema e aspetto")
class InterfacciaJpaTest {

    private final TemaInterfacciaJpa tema = new TemaInterfacciaJpa();
    private final AspettoInterfacciaJpa aspetto = new AspettoInterfacciaJpa();

    @ParameterizedTest(name = "{0}")
    @EnumSource(TemaInterfaccia.class)
    @DisplayName("Ogni tema va e torna con il suo codice")
    void temaAndataERitorno(TemaInterfaccia scelto) {
        assertThat(tema.convertToEntityAttribute(tema.convertToDatabaseColumn(scelto))).isEqualTo(scelto);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(AspettoInterfaccia.class)
    @DisplayName("Ogni aspetto va e torna con il suo codice")
    void aspettoAndataERitorno(AspettoInterfaccia scelto) {
        assertThat(aspetto.convertToEntityAttribute(aspetto.convertToDatabaseColumn(scelto))).isEqualTo(scelto);
    }

    @Test
    @DisplayName("Senza scelta si salvano i predefiniti")
    void nullSalvaIPredefiniti() {
        assertThat(tema.convertToDatabaseColumn(null)).as("tema").isEqualTo("PINGUINI_ALLA_FRAGOLA");
        assertThat(aspetto.convertToDatabaseColumn(null)).as("aspetto").isEqualTo("CHIARO");
    }

    @ParameterizedTest(name = "«{0}»")
    @NullSource
    @ValueSource(strings = {"CHIARO", "SCURO", "DISPOSITIVO", "TEMA_TOLTO"})
    @DisplayName("Un tema non più previsto, come i codici d'aspetto della vecchia colonna, "
            + "si legge come il predefinito")
    void temaSconosciuto(String codice) {
        assertThat(tema.convertToEntityAttribute(codice)).isEqualTo(TemaInterfaccia.PREDEFINITO);
    }

    @ParameterizedTest(name = "«{0}»")
    @NullSource
    @ValueSource(strings = {"DISPOSITIVO", "ASPETTO_TOLTO", "chiaro"})
    @DisplayName("Un aspetto non più previsto si legge come il predefinito")
    void aspettoSconosciuto(String codice) {
        assertThat(aspetto.convertToEntityAttribute(codice)).isEqualTo(AspettoInterfaccia.PREDEFINITO);
    }
}
