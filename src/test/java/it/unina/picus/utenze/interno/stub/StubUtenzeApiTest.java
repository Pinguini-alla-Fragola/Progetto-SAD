package it.unina.picus.utenze.interno.stub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** La password comune degli account di prova del profilo skeleton viene dalla configurazione, mai dal codice. */
@DisplayName("Stub delle utenze del profilo skeleton: password configurata")
class StubUtenzeApiTest {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @ParameterizedTest(name = "[{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Senza password l'avvio si ferma con un messaggio chiaro")
    void passwordObbligatoria(String password) {
        assertThatThrownBy(() -> new StubUtenzeApi(encoder, password))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PICUS_SKELETON_PASSWORD");
    }

    @Test
    @DisplayName("Gli account di prova accedono con la password configurata, non con quella di un tempo")
    void accessoConLaPasswordConfigurata() {
        var stub = new StubUtenzeApi(encoder, "Password-skeleton-1");

        assertThat(stub.verificaCredenziali(StubUtenzeApi.BANCO, "Password-skeleton-1")).isPresent();
        assertThat(stub.verificaCredenziali(StubUtenzeApi.BANCO, "picus-demo")).isEmpty();
    }
}
