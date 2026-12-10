package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Test di integrazione della #376 senza proxy (story #373, criterio 4): la configurazione predefinita
 * (PICUS_FORWARD_HEADERS=none), in cui un client non può dichiarare un indirizzo diverso dal proprio.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.forward-headers-strategy=none")
@Import(PostgresqlDiProva.class)
@DisplayName("#376 Indirizzo IP senza proxy: X-Forwarded-For ignorato (Tomcat reale)")
class IndirizzoSenzaProxyTomcatTest extends IndirizzoClienteTomcat {

    @Test
    @DisplayName("X-Forwarded-For è ignorato: si annota l'indirizzo della connessione")
    void intestazioneIgnorata() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", CLIENT)).isEqualTo(CONNESSIONE);
    }

    @Test
    @DisplayName("Nemmeno Forwarded, X-Real-IP o una catena di indirizzi cambiano l'indirizzo annotato")
    void altreIntestazioniIgnorate() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", CLIENT + ", 10.0.0.5", "Forwarded", "for=" + CLIENT,
                "X-Real-IP", CLIENT)).isEqualTo(CONNESSIONE);
    }

    @Test
    @DisplayName("Un valore non valido in X-Forwarded-For non entra nel registro")
    void valoreNonValido() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", "mario.rossi@picus.test")).isEqualTo(CONNESSIONE);
    }
}