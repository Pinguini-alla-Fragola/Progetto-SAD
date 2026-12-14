package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Test di integrazione della #376 senza proxy (story #373, criterio 4): la configurazione predefinita
 * (PICUS_FORWARD_HEADERS=none), in cui un client non può dichiarare un indirizzo diverso dal proprio.
 *
 * <p>Annotazioni e proprietà sono le stesse di PagineErroreTomcatTest e delle altre classi su Tomcat reale senza
 * esigenze proprie: Spring riusa il loro contesto invece di avviare un altro Tomcat e un altro PostgreSQL.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "server.servlet.session.cookie.secure=false")
@Import(PostgresqlDiProva.class)
@DisplayName("#376 Indirizzo IP senza proxy: X-Forwarded-For ignorato (Tomcat reale)")
@Tag("integrazione")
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
}
