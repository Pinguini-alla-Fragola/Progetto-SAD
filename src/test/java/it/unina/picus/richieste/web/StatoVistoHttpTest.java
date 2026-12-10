package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

@Tag("unit")
@DisplayName("STATE-105 · Stato visto nell'intestazione If-Match")
class StatoVistoHttpTest {

    @ParameterizedTest
    @ValueSource(strings = {"IN_PROGRAMMAZIONE", "\"IN_PROGRAMMAZIONE\"", " IN_PROGRAMMAZIONE "})
    void leggeLoStatoAncheTraVirgolette(String valore) {
        assertThat(StatoVistoHttp.di(valore)).containsExactly(StatoRichiesta.IN_PROGRAMMAZIONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"W/\"IN_PROGRAMMAZIONE\"", " W/\"IN_PROGRAMMAZIONE\" ", "W/\"CREATA\", W/\"IN_PROGRAMMAZIONE\""})
    void unTagDeboleNonAmmetteNessunoStato(String valore) {
        assertThat(StatoVistoHttp.di(valore)).isNotNull().isEmpty();
    }

    @Test
    void conTagDeboliEFortiContanoSoloIForti() {
        assertThat(StatoVistoHttp.di("W/\"CREATA\", \"PRESA_IN_CARICO\", \"IN_PROGRAMMAZIONE\""))
                .containsExactlyInAnyOrder(StatoRichiesta.PRESA_IN_CARICO, StatoRichiesta.IN_PROGRAMMAZIONE);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "*"})
    void senzaStatoIlComandoValeSullaPraticaComE(String valore) {
        assertThat(StatoVistoHttp.di(valore)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"in_programmazione\"", "\"precedente\"", "W/\"in_programmazione\"",
        "\"CREATA\", \"ALTRO\""})
    void unTagSconosciutoNonCorrisponde(String valore) {
        assertThat(StatoVistoHttp.di(valore)).doesNotContain(StatoRichiesta.IN_PROGRAMMAZIONE);
    }

    @Test
    void unTagDeboleSconosciutoNonImpedisceUnTagForteCheCorrisponde() {
        assertThat(StatoVistoHttp.di("W/\"precedente\", \"IN_PROGRAMMAZIONE\""))
                .containsExactly(StatoRichiesta.IN_PROGRAMMAZIONE);
        assertThat(StatoVistoHttp.di("\"precedente\", \"IN_PROGRAMMAZIONE\""))
                .containsExactly(StatoRichiesta.IN_PROGRAMMAZIONE);
    }

    @Test
    void unaListaSenzaTagRiconosciutiNonAmmetteNessunoStato() {
        assertThat(StatoVistoHttp.di("W/\"precedente\", \"altro\"")).isNotNull().isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"a,IN_PROGRAMMAZIONE\"", "\"x, IN_PROGRAMMAZIONE ,y\"", "\"a,*,b\"",
        "W/\"a,\"IN_PROGRAMMAZIONE", "\"a, *\""})
    void leVirgoleDentroUnTagNonSeparano(String valore) {
        assertThat(StatoVistoHttp.di(valore)).isNotNull().isEmpty();
    }

    @Test
    void unTagConVirgoleNonNascondeUnSecondoTagForte() {
        assertThat(StatoVistoHttp.di("\"a,CREATA,*\", \"IN_PROGRAMMAZIONE\""))
                .containsExactly(StatoRichiesta.IN_PROGRAMMAZIONE);
        assertThat(StatoVistoHttp.di("W/\"x,IN_PROGRAMMAZIONE\",\"CREATA\""))
                .containsExactly(StatoRichiesta.CREATA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"CREATA\", *", "*, \"CREATA\"", "\"CREATA\", *, \"IN_PROGRAMMAZIONE\"",
        "\"IN_PROGRAMMAZIONE"})
    void ilJollyDentroUnElencoEIlTagNonChiusoNonCorrispondonoANulla(String valore) {
        assertThat(StatoVistoHttp.di(valore)).isNotNull().isEmpty();
    }

    @Test
    void ilJollyTraVirgoletteEUnTagOpacoQualsiasi() {
        assertThat(StatoVistoHttp.di("\"*\", \"CREATA\"")).containsExactly(StatoRichiesta.CREATA);
    }
}
