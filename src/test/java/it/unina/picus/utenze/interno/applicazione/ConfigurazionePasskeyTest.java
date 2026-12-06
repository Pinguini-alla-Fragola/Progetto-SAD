package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RelyingParty;

@Tag("unit")
class ConfigurazionePasskeyTest {

    private final ConfigurazionePasskey configurazione = new ConfigurazionePasskey();
    private final CredentialRepository credenziali = mock(CredentialRepository.class);

    @Test
    void identificativoEOrigineDerivanoDall_indirizzoPubblico() {
        RelyingParty rp = configurazione.relyingParty(credenziali, "https://picus.esempio.it", "", "");

        assertThat(rp.getIdentity().getId()).isEqualTo("picus.esempio.it");
        assertThat(rp.getOrigins()).containsExactly("https://picus.esempio.it");
    }

    @Test
    void laPortaFaParteDell_origineMaNonDell_identificativo() {
        RelyingParty rp = configurazione.relyingParty(credenziali, "http://localhost:8080", "", "");

        assertThat(rp.getIdentity().getId()).isEqualTo("localhost");
        assertThat(rp.getOrigins()).containsExactly("http://localhost:8080");
    }

    @Test
    void unIdentificativoDiDominioSuperioreBloccaL_avvio() {
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "https://picus.esempio.it", "esempio.it",
                "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "https://picus.esempio.gov.it", "gov.it",
                "")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unIdentificativoForzatoUgualeAll_hostEAmmesso() {
        RelyingParty rp = configurazione.relyingParty(credenziali, "https://picus.esempio.it", "picus.esempio.it", "");

        assertThat(rp.getIdentity().getId()).isEqualTo("picus.esempio.it");
    }

    @Test
    void unIdentificativoNonCoerenteConL_origineBloccaL_avvio() {
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "https://picus.esempio.it", "altro.it", ""))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "https://picus.esempio.it", "",
                "https://altro.it")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unIndirizzoSenzaSchemaONonValidoBloccaL_avvio() {
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "picus.esempio.it", "", ""))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void l_origineDeveUsareHttpsEHttpSoloInLocale() {
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "http://picus.esempio.it", "", ""))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "https://picus.esempio.it", "",
                "http://picus.esempio.it")).isInstanceOf(IllegalStateException.class);
        assertThat(configurazione.relyingParty(credenziali, "http://127.0.0.1:8080", "", "").getIdentity().getId())
                .isEqualTo("127.0.0.1");
    }

    @Test
    void l_origineForzataDeveEssereCanonica() {
        for (String origine : new String[] { "https://picus.esempio.it/app", "https://picus.esempio.it?x=1",
                "https://utente@picus.esempio.it", "https://picus.esempio.it#a" }) {
            assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "https://picus.esempio.it", "", origine))
                    .as(origine).isInstanceOf(IllegalStateException.class);
        }
        RelyingParty rp = configurazione.relyingParty(credenziali, "https://picus.esempio.it", "",
                "https://picus.esempio.it:8443");
        assertThat(rp.getOrigins()).containsExactly("https://picus.esempio.it:8443");
    }

    @Test
    void unIdentificativoDiPrimoLivelloBloccaL_avvio() {
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, "https://picus.esempio.it", "it", ""))
                .isInstanceOf(IllegalStateException.class);
    }
}
