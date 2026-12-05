package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;

/** Regole dell'anagrafica OPT condivise da registrazione manuale e importazione. */
@Tag("unit")
@DisplayName("Validazione dell'anagrafica OPT")
class ValidazioneAnagraficaOptTest {

    private static final String CODICE_FISCALE = "12345678903";

    @Test
    @DisplayName("Spazi esterni tolti, codice struttura in maiuscolo, comune ed email in minuscolo")
    void normalizza() {
        DatiOpt dati = ValidazioneAnagraficaOpt.valida(new ComandoRegistrazioneOpt(
                "  opt-1 ", " Ente di prova ", " NAPOLI ", " 12345678903 ", " Ente@Picus.Test "));

        assertThat(dati).isEqualTo(new DatiOpt("OPT-1", "Ente di prova", "napoli", CODICE_FISCALE, "ente@picus.test"));
    }

    @Test
    @DisplayName("Il primo campo mancante nell'ordine del modulo ferma la lettura")
    void primoCampoMancante() {
        assertErrore(comando(null, null, null, null, null), "codiceStruttura", "Il codice struttura è obbligatorio.");
        assertErrore(comando("OPT-1", " ", null, null, null), "nome", "Il nome della OPT è obbligatorio.");
        assertErrore(comando("OPT-1", "Ente", "", null, null), "comuneCodice", "Il comune è obbligatorio.");
        assertErrore(comando("OPT-1", "Ente", "napoli", null, null), "codiceFiscale",
                "Il codice fiscale è obbligatorio.");
        assertErrore(comando("OPT-1", "Ente", "napoli", CODICE_FISCALE, null), "email",
                "Inserisci un indirizzo email valido.");
    }

    @Test
    @DisplayName("Le lunghezze massime valgono sul testo ripulito")
    void lunghezzeMassime() {
        String codice = "c".repeat(ValidazioneAnagraficaOpt.LUNGHEZZA_MAX_CODICE_STRUTTURA);
        String nome = "n".repeat(ValidazioneAnagraficaOpt.LUNGHEZZA_MAX_NOME);
        String comune = "m".repeat(ValidazioneAnagraficaOpt.LUNGHEZZA_MAX_COMUNE_CODICE);

        assertThat(ValidazioneAnagraficaOpt.valida(comando(" " + codice + " ", nome, comune, CODICE_FISCALE,
                "ente@picus.test")).codiceStruttura()).isEqualTo(codice.toUpperCase());
        assertErrore(comando(codice + "c", nome, comune, CODICE_FISCALE, "ente@picus.test"), "codiceStruttura",
                "Il codice struttura non può superare 30 caratteri.");
        assertErrore(comando(codice, nome + "n", comune, CODICE_FISCALE, "ente@picus.test"), "nome",
                "Il nome della OPT non può superare 200 caratteri.");
        assertErrore(comando(codice, nome, comune + "m", CODICE_FISCALE, "ente@picus.test"), "comuneCodice",
                "Il codice del comune non può superare 50 caratteri.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"senza-chiocciola", "a@b", "a@@picus.test", "Nome <ente@picus.test>"})
    @DisplayName("Un'email senza il formato di un singolo indirizzo è rifiutata")
    void emailNonValida(String email) {
        assertThatThrownBy(() -> ValidazioneAnagraficaOpt.valida(
                comando("OPT-1", "Ente", "napoli", CODICE_FISCALE, email)))
                .isInstanceOfSatisfying(DatiOptNonValidiException.class,
                        ex -> assertThat(ex.getCampo()).isEqualTo("email"));
    }

    @Test
    @DisplayName("Un codice fiscale con il controllo finale errato è rifiutato")
    void codiceFiscaleNonValido() {
        assertErrore(comando("OPT-1", "Ente", "napoli", "12345678901", "ente@picus.test"), "codiceFiscale",
                "Il codice fiscale non è valido: servono 16 caratteri o 11 cifre e il controllo finale corretto.");
    }

    private static ComandoRegistrazioneOpt comando(String codice, String nome, String comune, String codiceFiscale,
            String email) {
        return new ComandoRegistrazioneOpt(codice, nome, comune, codiceFiscale, email);
    }

    private static void assertErrore(ComandoRegistrazioneOpt comando, String campo, String messaggio) {
        assertThatThrownBy(() -> ValidazioneAnagraficaOpt.valida(comando))
                .isInstanceOfSatisfying(DatiOptNonValidiException.class, ex -> {
                    assertThat(ex.getCampo()).isEqualTo(campo);
                    assertThat(ex.getMessage()).isEqualTo(messaggio);
                });
    }
}
