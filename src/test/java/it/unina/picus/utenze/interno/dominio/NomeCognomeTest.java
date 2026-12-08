package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * #363 · Nome e cognome della scheda trimestrale, ricavati dal nome dell'account dell'operatore. Con più di due parole
 * decide il codice fiscale; senza un codice utile il nome è la prima parola.
 */
@Tag("unit")
@DisplayName("Nome e cognome dell'operatore")
class NomeCognomeTest {

    @Test
    @DisplayName("Due parole: nome e cognome, anche con spazi in più e senza codice fiscale")
    void dueParole() {
        assertThat(NomeCognome.dividi("  Mario   Rossi ", null)).isEqualTo(new NomeCognome("Mario", "Rossi"));
        assertThat(NomeCognome.dividi("Cher", "CHRXXX80A41F839X")).isEqualTo(new NomeCognome("Cher", ""));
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

    @Test
    @DisplayName("Un codice mancante, corto o che non indica un confine lascia il nome alla prima parola")
    void senzaConfine() {
        NomeCognome primaParola = new NomeCognome("Maria", "Grazia Rossi");
        assertThat(NomeCognome.dividi("Maria Grazia Rossi", null)).isEqualTo(primaParola);
        assertThat(NomeCognome.dividi("Maria Grazia Rossi", "RSS")).isEqualTo(primaParola);
        assertThat(NomeCognome.dividi("Maria Grazia Rossi", "VRDLGU80A01F839X")).isEqualTo(primaParola);
    }

    @Test
    @DisplayName("Le lettere seguono le regole del codice fiscale: consonanti, vocali, X; per il nome 1ª, 3ª e 4ª")
    void lettereDelCodice() {
        assertThat(NomeCognome.codiceCognome("Fo")).isEqualTo("FOX");
        assertThat(NomeCognome.codiceCognome("D'Amico")).isEqualTo("DMC");
        assertThat(NomeCognome.codiceNome("Giuseppe")).isEqualTo("GPP");
        assertThat(NomeCognome.codiceNome("Nicolò")).isEqualTo("NCL");
        assertThat(NomeCognome.codiceNome("Ida")).isEqualTo("DIA");
    }
}
