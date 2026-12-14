package it.unina.picus.registro.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.shared.IntegrazioneTomcat;

/**
 * Test di integrazione della #376 senza proxy (story #373, criterio 4): la configurazione predefinita
 * (PICUS_FORWARD_HEADERS=none), in cui un client non può dichiarare un indirizzo diverso dal proprio.
 *
 * <p>Usa {@link IntegrazioneTomcat} come PagineErroreTomcatTest e le altre classi su Tomcat reale senza esigenze
 * proprie: Spring riusa il loro contesto invece di avviare un altro Tomcat.</p>
 */
@IntegrazioneTomcat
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
}
