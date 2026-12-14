package it.unina.picus.rendicontazioneremota.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;
import tools.jackson.databind.json.JsonMapper;

/** Il controllo delle scritture sospese vale per ogni gestore, quindi anche per l'inoltro al servizio. */
class ScrittureSospeseTest {

    private final ImpostazioniRendicontazione impostazioni = mock(ImpostazioniRendicontazione.class);
    private final ScrittureSospese controllo = new ScrittureSospese(impostazioni, JsonMapper.builder().build());

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void scritturaSospesa(String metodo) throws Exception {
        when(impostazioni.scrittureSospese()).thenReturn(true);
        MockHttpServletResponse risposta = new MockHttpServletResponse();

        boolean prosegue = controllo.preHandle(new MockHttpServletRequest(metodo, "/api/monitoraggio/schede"),
                risposta, new Object());

        assertThat(prosegue).isFalse();
        assertThat(risposta.getStatus()).isEqualTo(503);
        assertThat(risposta.getHeader("Retry-After")).isEqualTo("60");
        assertThat(risposta.getContentType()).startsWith("application/json");
        assertThat(risposta.getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .contains(ScrittureSospese.MESSAGGIO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD", "OPTIONS"})
    void letturaLibera(String metodo) throws Exception {
        when(impostazioni.scrittureSospese()).thenReturn(true);

        assertThat(controllo.preHandle(new MockHttpServletRequest(metodo, "/api/monitoraggio/trimestri"),
                new MockHttpServletResponse(), new Object())).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT"})
    void scrittureAttive(String metodo) throws Exception {
        when(impostazioni.scrittureSospese()).thenReturn(false);

        assertThat(controllo.preHandle(new MockHttpServletRequest(metodo, "/api/monitoraggio/schede"),
                new MockHttpServletResponse(), new Object())).isTrue();
    }
}
