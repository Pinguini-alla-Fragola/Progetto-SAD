package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Test di integrazione della #376 con il proxy fidato (story #373, criterio 4): PICUS_FORWARD_HEADERS=native e i
 * proxy interni predefiniti di Tomcat, che comprendono l'indirizzo di loopback da cui arriva il test. È la
 * configurazione dell'esercizio dietro il reverse proxy.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "server.forward-headers-strategy=native")
@Import(PostgresqlDiProva.class)
@DisplayName("#376 Indirizzo IP dietro un proxy fidato (Tomcat reale)")
@Tag("integrazione")
class IndirizzoDietroProxyFidatoTomcatTest extends IndirizzoClienteTomcat {

    @Test
    @DisplayName("Si annota l'indirizzo del client indicato dal proxy fidato")
    void indirizzoDalProxy() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", CLIENT)).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("In una catena di proxy fidati si annota il primo indirizzo che non è un proxy")
    void catenaDiProxy() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", CLIENT + ", 10.0.0.5, 192.168.1.10")).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("Un indirizzo falsificato dal client prima di quello aggiunto dal proxy non viene annotato")
    void indirizzoFalsificato() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", "198.51.100.66, " + CLIENT)).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("Senza X-Forwarded-For resta l'indirizzo della connessione")
    void senzaIntestazione() throws Exception {
        assertThat(indirizzoAnnotato()).isEqualTo(CONNESSIONE);
    }

    @Test
    @DisplayName("Un indirizzo IPv6 indicato dal proxy fidato si annota com'è")
    void indirizzoIpv6() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", "2001:db8::7")).isEqualTo("2001:db8::7");
    }

    @Test
    @DisplayName("Un testo che non è un indirizzo, passato da Tomcat come client, non entra nel registro")
    void valoreNonValido() throws Exception {
        // Dietro il proxy fidato Tomcat usa il valore di X-Forwarded-For senza controllarlo: solo la voce del
        // registro impedisce che un testo arbitrario venga conservato come indirizzo.
        assertThat(indirizzoAnnotato("X-Forwarded-For", "mario.rossi@picus.test")).isNull();
    }
}
