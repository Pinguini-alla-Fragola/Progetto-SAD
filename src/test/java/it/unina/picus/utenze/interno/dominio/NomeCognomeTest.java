package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * #363 · Nome e cognome della scheda trimestrale, ricavati dal nome dell'account dell'operatore. Con più di due
 * parole decide il codice fiscale; senza un codice utile il nome è la prima parola.
 */
@Tag("unit")
@DisplayName("Nome e cognome dell'operatore")
class NomeCognomeTest {

    @ParameterizedTest(name = "«{0}» con {1}")
    @CsvSource(nullValues = "NULLO", ignoreLeadingAndTrailingWhitespace = false, value = {
        "'  Mario   Rossi ',NULLO,Mario,Rossi",
        "Cher,CHRXXX80A41F839X,Cher,''"})
    @DisplayName("Due parole: nome e cognome, anche con spazi in più e senza codice fiscale")
    void dueParole(String completo, String codice, String nome, String cognome) {
        assertThat(NomeCognome.dividi(completo, codice)).isEqualTo(new NomeCognome(nome, cognome));
    }

    @ParameterizedTest(name = "{0} con {1}")
    @CsvSource({
        "Maria Grazia Rossi, RSSMGR80A41F839X, Maria Grazia, Rossi",
        "Anna De Luca, DLCNNA80A41F839X, Anna, De Luca",
        "Nicolò Maria Bianchi, BNCNLM80A01F839X, Nicolò Maria, Bianchi"})
    @DisplayName("Con più parole il confine è quello indicato dalle prime sei lettere del codice fiscale")
    void confineDalCodiceFiscale(String completo, String codice, String nome, String cognome) {
        assertThat(NomeCognome.dividi(completo, codice)).isEqualTo(new NomeCognome(nome, cognome));
        assertThat(NomeCognome.dividi(completo, codice.toLowerCase())).isEqualTo(new NomeCognome(nome, cognome));
    }

    @ParameterizedTest(name = "codice {0}")
    @NullSource
    @ValueSource(strings = {"RSS", "VRDLGU80A01F839X"})
    @DisplayName("Un codice mancante, corto o che non indica un confine lascia il nome alla prima parola")
    void senzaConfine(String codice) {
        assertThat(NomeCognome.dividi("Maria Grazia Rossi", codice))
                .isEqualTo(new NomeCognome("Maria", "Grazia Rossi"));
    }

    @ParameterizedTest(name = "cognome «{0}»: {1}")
    @CsvSource(quoteCharacter = '"', value = {"Fo, FOX", "D'Amico, DMC"})
    @DisplayName("Le lettere del cognome seguono le regole del codice fiscale: consonanti, vocali, X")
    void lettereDelCognome(String cognome, String lettere) {
        assertThat(NomeCognome.codiceCognome(cognome)).isEqualTo(lettere);
    }

    @ParameterizedTest(name = "nome «{0}»: {1}")
    @CsvSource({"Giuseppe, GPP", "Nicolò, NCL", "Ida, DIA"})
    @DisplayName("Le lettere del nome seguono le stesse regole; con quattro consonanti o più la 1ª, 3ª e 4ª")
    void lettereDelNome(String nome, String lettere) {
        assertThat(NomeCognome.codiceNome(nome)).isEqualTo(lettere);
    }
}
