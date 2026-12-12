package it.unina.picus.shared.eventi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Tipo di evento: produttore minuscolo, nome in PascalCase, chiave di instradamento del contratto. */
@Tag("unit")
@DisplayName("Eventi: tipo di evento e chiave di instradamento")
class TipoEventoTest {

    @Test
    @DisplayName("La chiave sul broker è produttore.nome, come nel contratto")
    void chiaveDiInstradamento() {
        TipoEvento tipo = new TipoEvento("utenze", "AccountAggiornato");

        assertThat(tipo.chiaveDiInstradamento()).isEqualTo("utenze.AccountAggiornato");
        assertThat(tipo.produttore()).isEqualTo("utenze");
        assertThat(tipo.nome()).isEqualTo("AccountAggiornato");
    }

    @ParameterizedTest(name = "{0}.{1} rifiutato")
    @CsvSource({"Utenze,AccountAggiornato", "utenze2,AccountAggiornato", "utenze,accountAggiornato",
            "utenze,Account.Aggiornato", "'',AccountAggiornato", "utenze,''"})
    @DisplayName("Produttore non minuscolo o nome non in PascalCase: rifiutati")
    void rifiutati(String produttore, String nome) {
        assertThatThrownBy(() -> new TipoEvento(produttore, nome)).isInstanceOf(IllegalArgumentException.class);
    }
}
