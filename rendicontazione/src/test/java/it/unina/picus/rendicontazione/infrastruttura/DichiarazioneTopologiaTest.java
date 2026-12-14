package it.unina.picus.rendicontazione.infrastruttura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.net.ConnectException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.AmqpAdmin;

/**
 * Exchange e code dichiarati all'avvio anche senza consumatori, ritentando finché il broker non risponde.
 */
@DisplayName("Dichiarazione della topologia AMQP")
class DichiarazioneTopologiaTest {

    @Test
    @DisplayName("ritenta finché il broker non risponde, poi smette")
    void ritentaPoiSmette() {
        AmqpAdmin amministrazione = mock(AmqpAdmin.class);
        doThrow(new AmqpConnectException(new ConnectException("rifiutata")))
            .doNothing()
            .when(amministrazione).initialize();
        DichiarazioneTopologia dichiarazione = new DichiarazioneTopologia(amministrazione);

        dichiarazione.dichiara();
        assertThat(dichiarazione.dichiarata()).isFalse();
        dichiarazione.dichiara();
        assertThat(dichiarazione.dichiarata()).isTrue();
        dichiarazione.dichiara();

        verify(amministrazione, times(2)).initialize();
    }

    @Test
    @DisplayName("con il broker raggiungibile dichiara al primo giro")
    void primoGiro() {
        AmqpAdmin amministrazione = mock(AmqpAdmin.class);
        doNothing().when(amministrazione).initialize();
        DichiarazioneTopologia dichiarazione = new DichiarazioneTopologia(amministrazione);

        dichiarazione.dichiara();

        assertThat(dichiarazione.dichiarata()).isTrue();
        verify(amministrazione).initialize();
    }
}
