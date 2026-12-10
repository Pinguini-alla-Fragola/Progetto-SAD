package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Elenchi dei temi e degli aspetti dell'interfaccia: nomi mostrati, valori predefiniti e lettura dei codici ricevuti
 * dall'API, che deve essere esatta.
 */
@Tag("unit")
@DisplayName("Tema e aspetto dell'interfaccia")
class TemaEAspettoInterfacciaTest {

    @Test
    @DisplayName("Due temi, Pinguini alla Fragola predefinito e Banco Alimentare della Campania")
    void temi() {
        assertThat(TemaInterfaccia.values()).extracting(TemaInterfaccia::etichetta)
            .containsExactly("Pinguini alla Fragola", "Banco Alimentare della Campania");
        assertThat(TemaInterfaccia.PREDEFINITO).isEqualTo(TemaInterfaccia.PINGUINI_ALLA_FRAGOLA);
    }

    @Test
    @DisplayName("Tre aspetti, Chiaro predefinito; «Come il dispositivo» ora si chiama «Automatico»")
    void aspetti() {
        assertThat(AspettoInterfaccia.values()).extracting(AspettoInterfaccia::etichetta)
            .containsExactly("Chiaro", "Scuro", "Automatico");
        assertThat(AspettoInterfaccia.PREDEFINITO).isEqualTo(AspettoInterfaccia.CHIARO);
    }

    @ParameterizedTest(name = "tema {0}")
    @EnumSource(TemaInterfaccia.class)
    @DisplayName("Ogni codice di tema dell'elenco si legge com'è")
    void codiceDiTemaEsatto(TemaInterfaccia tema) {
        assertThat(TemaInterfaccia.conCodice(tema.name())).contains(tema);
    }

    @ParameterizedTest(name = "aspetto {0}")
    @EnumSource(AspettoInterfaccia.class)
    @DisplayName("Ogni codice d'aspetto dell'elenco si legge com'è")
    void codiceDiAspettoEsatto(AspettoInterfaccia aspetto) {
        assertThat(AspettoInterfaccia.conCodice(aspetto.name())).contains(aspetto);
    }

    @ParameterizedTest(name = "«{0}»")
    @NullAndEmptySource
    @ValueSource(strings = {"banco_alimentare", "Banco_Alimentare", " BANCO_ALIMENTARE", "PINGUINI", "CHIARO",
        "SCURO", "DISPOSITIVO"})
    @DisplayName("Un codice di tema fuori elenco, scritto diverso o d'aspetto non è un tema")
    void temaFuoriElenco(String codice) {
        assertThat(TemaInterfaccia.conCodice(codice)).isEmpty();
    }

    @ParameterizedTest(name = "«{0}»")
    @NullAndEmptySource
    @ValueSource(strings = {"chiaro", "Scuro", "SCURO ", "DISPOSITIVO", "AUTO", "PINGUINI_ALLA_FRAGOLA"})
    @DisplayName("Un codice d'aspetto fuori elenco, scritto diverso o il vecchio DISPOSITIVO non è un aspetto")
    void aspettoFuoriElenco(String codice) {
        assertThat(AspettoInterfaccia.conCodice(codice)).isEmpty();
    }
}
