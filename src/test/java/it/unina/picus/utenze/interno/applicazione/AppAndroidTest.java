package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RelyingParty;

@Tag("unit")
@DisplayName("App Android collegata a PICUS")
class AppAndroidTest {

    // SHA-256 di prova: byte da 0x00 a 0x1F.
    private static final String IMPRONTA = "00:01:02:03:04:05:06:07:08:09:0A:0B:0C:0D:0E:0F:"
            + "10:11:12:13:14:15:16:17:18:19:1A:1B:1C:1D:1E:1F";
    private static final String ORIGINE = "android:apk-key-hash:AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8";

    @Test
    @DisplayName("Senza impronte nessuna app è collegata e non ci sono origini in più")
    void senzaImpronte() {
        AppAndroid app = new AppAndroid("it.unina.picus.app", "");

        assertSoftly(s -> {
            s.assertThat(app.collegata()).as("collegata").isFalse();
            s.assertThat(app.impronte()).as("impronte").isEmpty();
            s.assertThat(app.originiPasskey()).as("origini passkey").isEmpty();
        });
    }

    @Test
    @DisplayName("Le impronte di keytool diventano maiuscole, senza doppioni, e danno l'origine apk-key-hash")
    void impronteNormalizzate() {
        String altra = IMPRONTA.replace("00:", "FF:");
        AppAndroid app = new AppAndroid(" it.unina.picus.app ",
                IMPRONTA.toLowerCase() + ", " + IMPRONTA + "\n" + altra);

        assertThat(app.pacchetto()).isEqualTo("it.unina.picus.app");
        assertThat(app.impronte()).containsExactly(IMPRONTA, altra);
        assertThat(app.originiPasskey()).hasSize(2).contains(ORIGINE);
    }

    @ParameterizedTest(name = "pacchetto \"{0}\", impronte \"{1}\": errore su {2}")
    @CsvSource({
            "it.unina.picus.app, AB:CD, picus.app-android.impronte",
            "picus, " + IMPRONTA + ", picus.app-android.pacchetto"
    })
    @DisplayName("Un'impronta o un pacchetto non validi fermano l'avvio con un messaggio chiaro")
    void valoriNonValidi(String pacchetto, String impronte, String proprieta) {
        assertThatThrownBy(() -> new AppAndroid(pacchetto, impronte))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(proprieta);
    }

    @Test
    @DisplayName("Le passkey accettano l'origine del sito e quella dell'app, con lo stesso rp-id")
    void originiDellaRelyingParty() {
        RelyingParty rp = new ConfigurazionePasskey().relyingParty(mock(CredentialRepository.class),
                new AppAndroid("it.unina.picus.app", IMPRONTA), "https://picus.esempio.it", "", "");

        assertThat(rp.getIdentity().getId()).isEqualTo("picus.esempio.it");
        assertThat(rp.getOrigins()).containsExactlyInAnyOrder("https://picus.esempio.it", ORIGINE);
    }
}
