package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

@Tag("unit")
@DisplayName("STATE-105 · Stato visto nell'intestazione If-Match")
class StatoVistoHttpTest {

    @ParameterizedTest
    @ValueSource(strings = {"IN_PROGRAMMAZIONE", "\"IN_PROGRAMMAZIONE\"", "W/\"IN_PROGRAMMAZIONE\"", " IN_PROGRAMMAZIONE "})
    void leggeLoStatoAncheTraVirgolette(String valore) {
        assertThat(StatoVistoHttp.di(valore)).isEqualTo(StatoRichiesta.IN_PROGRAMMAZIONE);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "*"})
    void senzaStatoIlComandoValeSullaPraticaComE(String valore) {
        assertThat(StatoVistoHttp.di(valore)).isNull();
    }

    @Test
    void unValoreSconosciutoEUnErroreDelClient() {
        assertThatThrownBy(() -> StatoVistoHttp.di("\"in_programmazione\""))
                .isInstanceOf(DatiRichiestaNonValidiException.class);
    }
}
