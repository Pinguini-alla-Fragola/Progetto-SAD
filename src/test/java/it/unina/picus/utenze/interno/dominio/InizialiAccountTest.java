package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Test di unità della #381 sulle iniziali mostrate nel cerchio che apre il menu dell'account (story #378, criterio 1).
 *
 * I casi seguono le classi di equivalenza del Javadoc di InizialiAccount.di: nome di una sola parola, di due o più
 * parole (contano la prima e l'ultima), parole che iniziano con segni di punteggiatura (conta la prima lettera o
 * cifra), parole fatte solo di segni (ignorate) e nome senza lettere né cifre, nullo o vuoto (segno di ripiego).
 */
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Iniziali del cerchio del menu dell'account")
class InizialiAccountTest {

    @ParameterizedTest(name = "«{0}» -> {1}")
    @CsvSource(delimiter = '|', value = {
        "Caritas | C",
        "caritas | C",
        "Banco Alimentare | BA",
        "Banco Alimentare della Campania | BC",
        "Mario Bianchi | MB",
        "Caritas – Napoli | CN",
        "Banco (Napoli) | BN",
        "«Aurora» onlus | AO",
        "OPT 2 | O2",
        "3 Fontane | 3F",
        "àncora | À",
        "Élite Solidale | ÉS"
    })
    @DisplayName("Prima lettera o cifra della prima e dell'ultima parola, in maiuscolo")
    void iniziali(String nome, String attese) {
        assertThat(InizialiAccount.di(nome)).isEqualTo(attese);
    }

    @Test
    @DisplayName("Spazi in testa, in coda e ripetuti non creano parole vuote")
    void spaziIgnorati() {
        assertThat(InizialiAccount.di("   Banco    Napoli   ")).isEqualTo("BN");
        assertThat(InizialiAccount.di("\tBanco\nNapoli")).isEqualTo("BN");
    }

    @Test
    @DisplayName("Una parola fatta solo di segni non conta, né come prima né come ultima")
    void paroleDiSoliSegni() {
        assertThat(InizialiAccount.di("Caritas –")).isEqualTo("C");
        assertThat(InizialiAccount.di("– Caritas")).isEqualTo("C");
        assertThat(InizialiAccount.di("Caritas - - Napoli")).isEqualTo("CN");
    }

    @ParameterizedTest(name = "«{0}»")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "–", "- - -", "(...)", "!?"})
    @DisplayName("Senza lettere né cifre il cerchio mostra il segno di ripiego, mai un testo vuoto")
    void senzaIniziali(String nome) {
        assertThat(InizialiAccount.di(nome)).isEqualTo(InizialiAccount.SENZA_INIZIALI).isEqualTo("?");
    }

    @Test
    @DisplayName("Il risultato ha sempre una o due iniziali, anche per nomi molto lunghi")
    void alPiuDueIniziali() {
        String lungo = "Associazione di volontariato per la distribuzione degli aiuti alimentari nel quartiere";

        assertThat(InizialiAccount.di(lungo)).isEqualTo("AQ").hasSize(2);
    }
}
