package it.unina.picus.utenze.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@DisplayName("Password delle impostazioni del Banco da configurazione")
class PasswordImpostazioniTest {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @Test
    @DisplayName("Vuota con la protezione spenta per scelta: nessun tentativo corrisponde")
    void vuotaConProtezioneSpenta() {
        var password = new PasswordImpostazioni(encoder, "", "spenta");
        assertFalse(password.configurata());
        assertFalse(password.corrisponde("   "));
        assertFalse(password.corrisponde(""));
    }

    @Test
    @DisplayName("Vuota senza una scelta esplicita: l'avvio si ferma e dice cosa impostare")
    void vuotaSenzaScelta() {
        var errore = assertThrows(IllegalStateException.class, () -> new PasswordImpostazioni(encoder, "", "attiva"));
        assertTrue(errore.getMessage().contains("PICUS_IMPOSTAZIONI_PASSWORD"));
        assertTrue(errore.getMessage().contains("PICUS_IMPOSTAZIONI_PROTEZIONE=spenta"));
    }

    @Test
    @DisplayName("Un valore della protezione diverso da attiva o spenta ferma l'avvio, con o senza password")
    void protezioneNonValida() {
        assertThrows(IllegalStateException.class, () -> new PasswordImpostazioni(encoder, "", "Spenta"));
        assertThrows(IllegalStateException.class, () -> new PasswordImpostazioni(encoder, "", ""));
        assertThrows(IllegalStateException.class,
                () -> new PasswordImpostazioni(encoder, "città-del-banco-2026", "no"));
    }

    @Test
    @DisplayName("Con la password la protezione resta attiva anche se è stata scelta spenta")
    void passwordVinceSullaScelta() {
        assertTrue(new PasswordImpostazioni(encoder, "città-del-banco-2026", "spenta").configurata());
    }

    @Test
    @DisplayName("Fatta solo di spazi, anche lunga: l'avvio si ferma invece di spegnere la protezione")
    void soloSpazi() {
        assertThrows(IllegalStateException.class, () -> new PasswordImpostazioni(encoder, " ", "attiva"));
        assertThrows(IllegalStateException.class,
                () -> new PasswordImpostazioni(encoder, " ".repeat(20), "attiva"));
        assertThrows(IllegalStateException.class,
                () -> new PasswordImpostazioni(encoder, "\t".repeat(14), "attiva"));
    }

    @Test
    @DisplayName("Configurata: corrisponde solo la stessa password, anche con lettere accentate")
    void confronto() {
        var password = new PasswordImpostazioni(encoder, "città-del-banco-2026", "attiva");
        assertTrue(password.configurata());
        assertTrue(password.corrisponde("città-del-banco-2026"));
        assertFalse(password.corrisponde("citta-del-banco-2026"));
        assertFalse(password.corrisponde("città-del-banco-2026 "));
        assertFalse(password.corrisponde(null));
        assertFalse(password.corrisponde(""));
    }

    @Test
    @DisplayName("Meno di 12 caratteri o oltre 72 byte: l'avvio si ferma")
    void lunghezza() {
        assertThrows(IllegalStateException.class, () -> new PasswordImpostazioni(encoder, "corta-11ch!", "attiva"));
        assertThrows(IllegalStateException.class, () -> new PasswordImpostazioni(encoder, "è".repeat(37), "attiva"));
        assertTrue(new PasswordImpostazioni(encoder, "dodici-caratt", "attiva").configurata());
        assertTrue(new PasswordImpostazioni(encoder, "a".repeat(72), "attiva").configurata());
    }

    @Test
    @DisplayName("Un tentativo oltre 72 byte non corrisponde, anche se l'inizio coincide")
    void tentativoTroppoLungo() {
        String base = "a".repeat(72);
        var password = new PasswordImpostazioni(encoder, base, "attiva");
        assertFalse(password.corrisponde(base + "b"));
    }
}
