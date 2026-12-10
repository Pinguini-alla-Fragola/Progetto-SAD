package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Test di integrazione della #376 con le intestazioni del proxy attive ma una connessione che non arriva da un proxy
 * fidato (story #373, criterio 4): Tomcat interpreta X-Forwarded-For solo se la connessione viene da un indirizzo
 * di server.tomcat.remoteip.internal-proxies, qui ristretto a un indirizzo diverso da quello del test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.forward-headers-strategy=native",
        "server.tomcat.remoteip.internal-proxies=10\\.255\\.255\\.254"
})
@Import(PostgresqlDiProva.class)
@DisplayName("#376 Indirizzo IP da un proxy non fidato: X-Forwarded-For ignorato (Tomcat reale)")
@Tag("integrazione")
class IndirizzoDaProxyNonFidatoTomcatTest extends IndirizzoClienteTomcat {

    @Test
    @DisplayName("Da una connessione non fidata X-Forwarded-For è ignorato")
    void intestazioneIgnorata() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", CLIENT)).isEqualTo(CONNESSIONE);
    }

    @Test
    @DisplayName("Dichiararsi il proxy fidato nella catena non basta")
    void catenaFalsificata() throws Exception {
        assertThat(indirizzoAnnotato("X-Forwarded-For", CLIENT + ", 10.255.255.254")).isEqualTo(CONNESSIONE);
    }
}