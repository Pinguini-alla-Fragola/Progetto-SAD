package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RelyingParty;

/**
 * Identificativo (rp-id) e origine delle passkey derivati dall'indirizzo pubblico, con gli eventuali valori forzati
 * dalla configurazione: le combinazioni incoerenti o insicure bloccano l'avvio.
 */
@Tag("unit")
@DisplayName("Configurazione della relying party delle passkey")
class ConfigurazionePasskeyTest {

    private static final AppAndroid SENZA_APP = new AppAndroid("it.unina.picus.app", "");

    private final ConfigurazionePasskey configurazione = new ConfigurazionePasskey();
    private final CredentialRepository credenziali = mock(CredentialRepository.class);

    @ParameterizedTest(name = "{0}, rp-id \"{1}\", origine \"{2}\" -> {3} su {4}")
    @CsvSource({
            // identificativo e origine derivano dall'indirizzo pubblico
            "https://picus.esempio.it, '', '', picus.esempio.it, https://picus.esempio.it",
            // la porta fa parte dell'origine ma non dell'identificativo
            "http://localhost:8080, '', '', localhost, http://localhost:8080",
            // http è ammesso solo in locale
            "http://127.0.0.1:8080, '', '', 127.0.0.1, http://127.0.0.1:8080",
            // un identificativo forzato uguale all'host è ammesso
            "https://picus.esempio.it, picus.esempio.it, '', picus.esempio.it, https://picus.esempio.it",
            // un'origine forzata canonica, anche con una porta, è ammessa
            "https://picus.esempio.it, '', https://picus.esempio.it:8443, picus.esempio.it, "
                    + "https://picus.esempio.it:8443"
    })
    @DisplayName("Configurazioni ammesse: identificativo e unica origine attesi")
    void configurazioneAmmessa(String indirizzo, String rpId, String origine, String idAtteso,
            String origineAttesa) {
        RelyingParty rp = configurazione.relyingParty(credenziali, SENZA_APP, indirizzo, rpId, origine);

        assertThat(rp.getIdentity().getId()).isEqualTo(idAtteso);
        assertThat(rp.getOrigins()).containsExactly(origineAttesa);
    }

    @ParameterizedTest(name = "{3}: {0}, rp-id \"{1}\", origine \"{2}\"")
    @CsvSource({
            "https://picus.esempio.it, esempio.it, '', identificativo di dominio superiore",
            "https://picus.esempio.gov.it, gov.it, '', identificativo di dominio superiore",
            "https://picus.esempio.it, it, '', identificativo di primo livello",
            "https://picus.esempio.it, altro.it, '', identificativo non coerente con l'origine",
            "https://picus.esempio.it, '', https://altro.it, origine non coerente con l'identificativo",
            "picus.esempio.it, '', '', indirizzo senza schema",
            "http://picus.esempio.it, '', '', http fuori dal locale",
            "https://picus.esempio.it, '', http://picus.esempio.it, origine forzata in http",
            "https://picus.esempio.it, '', https://picus.esempio.it/app, origine forzata con percorso",
            "https://picus.esempio.it, '', https://picus.esempio.it?x=1, origine forzata con query",
            "https://picus.esempio.it, '', https://utente@picus.esempio.it, origine forzata con utente",
            "https://picus.esempio.it, '', https://picus.esempio.it#a, origine forzata con frammento"
    })
    @DisplayName("Configurazioni incoerenti o insicure bloccano l'avvio")
    void configurazioneRifiutata(String indirizzo, String rpId, String origine, String caso) {
        assertThatThrownBy(() -> configurazione.relyingParty(credenziali, SENZA_APP, indirizzo, rpId, origine))
                .as(caso)
                .isInstanceOf(IllegalStateException.class);
    }
}
