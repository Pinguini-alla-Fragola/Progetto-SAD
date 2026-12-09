package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.net.URI;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;

/** Link dell'accordo a distanza (#120): solo un indirizzo HTTP o HTTPS che si può aprire. */
@Tag("unit")
@Tag("issue-120")
@DisplayName("Validazione del link dell'accordo a distanza")
class ValidazioneAccordoTest {

    private static final Instant ORA = Instant.parse("2030-03-01T08:00:00Z");
    private static final Instant DATA = Instant.parse("2030-03-14T09:30:00Z");

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"https://meet.example.org:99999/picus", "https://meet.example.org:65536/picus"})
    @DisplayName("Una porta esplicita fuori intervallo è un errore sul campo link")
    void portaFuoriIntervallo(String link) {
        Throwable errore = catchThrowable(
                () -> ValidazioneAccordo.valida(new AccordoADistanza(DATA, URI.create(link)), ORA));

        assertThat(errore).isInstanceOf(DatiRichiestaNonValidiException.class);
        assertThat(((DatiRichiestaNonValidiException) errore).campi()).containsOnlyKeys("link");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"https://meet.example.org/picus", "https://meet.example.org:65535/picus",
        "http://meet.example.org:8080/picus"})
    @DisplayName("Senza porta o con una porta valida il link resta com'è")
    void portaValida(String link) {
        var accordo = (AccordoADistanza) ValidazioneAccordo.valida(new AccordoADistanza(DATA, URI.create(link)), ORA);

        assertThat(accordo.link()).hasToString(link);
    }
}
