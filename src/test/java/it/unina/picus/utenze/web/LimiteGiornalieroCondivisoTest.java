package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.interno.applicazione.RecuperoPasswordService;
import it.unina.picus.utenze.interno.applicazione.ReinvioLinkSuRichiesta;
import it.unina.picus.utenze.interno.applicazione.RichiestaRecuperoPassword;
import tools.jackson.databind.json.JsonMapper;

/**
 * Un solo budget giornaliero di email per indirizzo fra recupero della password e reinvio dell'attivazione (SEC-110):
 * i due controller ricevono dal contesto lo stesso limitatore, mentre i limiti di 5 minuti restano separati.
 */
@Tag("unit")
@DisplayName("Limite giornaliero condiviso fra recupero della password e reinvio dell'attivazione")
class LimiteGiornalieroCondivisoTest {

    private static final String EMAIL = "vittima@picus.test";
    private static final int MASSIMO_AL_GIORNO = 10;

    private final OrologioMobile orologio = new OrologioMobile(Instant.parse("2026-12-10T08:00:00Z"));
    private final RichiestaRecuperoPassword richiestaRecupero = mock(RichiestaRecuperoPassword.class);
    private final ReinvioLinkSuRichiesta reinvioLink = mock(ReinvioLinkSuRichiesta.class);

    private final ApplicationContextRunner contesto = new ApplicationContextRunner()
            .withPropertyValues("picus.utenze.email-senza-sessione.max-al-giorno=" + MASSIMO_AL_GIORNO,
                    "picus.utenze.email-senza-sessione.max-al-giorno-totale=" + 3 * MASSIMO_AL_GIORNO,
                    "picus.utenze.passkey.max-conferme=10")
            .withUserConfiguration(ConfigurazioneLimitatori.class)
            .withBean(Clock.class, () -> orologio)
            .withBean(JsonMapper.class, () -> JsonMapper.builder().build())
            .withBean(RecuperoPasswordService.class, () -> mock(RecuperoPasswordService.class))
            .withBean(RichiestaRecuperoPassword.class, () -> richiestaRecupero)
            .withBean(ReinvioLinkSuRichiesta.class, () -> reinvioLink)
            .withBean(RecuperoPasswordController.class)
            .withBean(ReinvioAttivazioneController.class);

    @Test
    @DisplayName("Dopo 10 richieste di recupero il reinvio dell'attivazione per lo stesso indirizzo risponde 429")
    void recuperoConsumaIlBudgetDelReinvio() {
        when(richiestaRecupero.richiedi(anyString())).thenReturn(true);
        when(reinvioLink.richiedi(anyString())).thenReturn(true);

        contesto.run(ctx -> {
            var recupero = ctx.getBean(RecuperoPasswordController.class);
            var reinvio = ctx.getBean(ReinvioAttivazioneController.class);
            for (int i = 0; i < MASSIMO_AL_GIORNO; i++) {
                assertThat(recupero.richiediLink(new RecuperoPasswordController.RichiestaRecupero(EMAIL), richiesta())
                        .getStatusCode()).as("recupero %d", i + 1).isEqualTo(HttpStatus.OK);
                orologio.avanza(Duration.ofMinutes(10));
            }

            assertThat(reinvio.richiediNuovoLink(new ReinvioAttivazioneController.RichiestaReinvio(" Vittima@Picus.TEST "), richiesta())
                    .getStatusCode()).as("stesso indirizzo scritto in un altro modo").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(reinvio.richiediNuovoLink(new ReinvioAttivazioneController.RichiestaReinvio("altra@picus.test"), richiesta())
                    .getStatusCode()).as("un altro indirizzo ha il suo budget").isEqualTo(HttpStatus.OK);
        });

        verify(richiestaRecupero, times(MASSIMO_AL_GIORNO)).richiedi(EMAIL);
        verify(reinvioLink, times(1)).richiedi(anyString());
    }

    @Test
    @DisplayName("Dopo 10 nuovi link di attivazione il recupero della password per lo stesso indirizzo risponde 429")
    void reinvioConsumaIlBudgetDelRecupero() {
        when(richiestaRecupero.richiedi(anyString())).thenReturn(true);
        when(reinvioLink.richiedi(anyString())).thenReturn(true);

        contesto.run(ctx -> {
            var recupero = ctx.getBean(RecuperoPasswordController.class);
            var reinvio = ctx.getBean(ReinvioAttivazioneController.class);
            for (int i = 0; i < MASSIMO_AL_GIORNO; i++) {
                assertThat(reinvio.richiediNuovoLink(new ReinvioAttivazioneController.RichiestaReinvio(EMAIL), richiesta())
                        .getStatusCode()).as("reinvio %d", i + 1).isEqualTo(HttpStatus.OK);
                orologio.avanza(Duration.ofMinutes(10));
            }

            assertThat(recupero.richiediLink(new RecuperoPasswordController.RichiestaRecupero(EMAIL), richiesta())
                    .getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

            orologio.avanza(Duration.ofHours(23));
            assertThat(recupero.richiediLink(new RecuperoPasswordController.RichiestaRecupero(EMAIL), richiesta())
                    .getStatusCode()).as("i primi invii sono usciti dalle 24 ore").isEqualTo(HttpStatus.OK);
        });

        verify(reinvioLink, times(MASSIMO_AL_GIORNO)).richiedi(EMAIL);
        verify(richiestaRecupero, times(1)).richiedi(EMAIL);
    }

    @Test
    @DisplayName("I limiti di 5 minuti restano separati: tre recuperi non fermano il reinvio")
    void limitiBreviSeparati() {
        when(richiestaRecupero.richiedi(anyString())).thenReturn(true);
        when(reinvioLink.richiedi(anyString())).thenReturn(true);

        contesto.run(ctx -> {
            var recupero = ctx.getBean(RecuperoPasswordController.class);
            var reinvio = ctx.getBean(ReinvioAttivazioneController.class);
            for (int i = 0; i < 3; i++) {
                assertThat(recupero.richiediLink(new RecuperoPasswordController.RichiestaRecupero(EMAIL), richiesta())
                        .getStatusCode()).isEqualTo(HttpStatus.OK);
            }
            assertThat(recupero.richiediLink(new RecuperoPasswordController.RichiestaRecupero(EMAIL), richiesta())
                    .getStatusCode()).as("quarto recupero in 5 minuti").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

            assertThat(reinvio.richiediNuovoLink(new ReinvioAttivazioneController.RichiestaReinvio(EMAIL), richiesta())
                    .getStatusCode()).as("il reinvio ha il suo limite breve").isEqualTo(HttpStatus.OK);
        });
    }

    @Test
    @DisplayName("Esaurito il limite di un'origine, dalla stessa email si può scrivere da un'altra; il messaggio non promette minuti")
    void altraOrigine() {
        when(richiestaRecupero.richiedi(anyString())).thenReturn(true);

        contesto.run(ctx -> {
            var recupero = ctx.getBean(RecuperoPasswordController.class);
            var corpo = new RecuperoPasswordController.RichiestaRecupero(EMAIL);
            for (int i = 0; i < MASSIMO_AL_GIORNO; i++) {
                recupero.richiediLink(corpo, richiesta());
                orologio.avanza(Duration.ofMinutes(10));
            }

            var rifiutata = recupero.richiediLink(corpo, richiesta());
            assertThat(rifiutata.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(rifiutata.getBody()).isEqualTo(new ErroreApi("TOO_MANY_REQUESTS",
                    "Hai fatto troppe richieste per questo indirizzo. Riprova più tardi.", Map.of()));

            var titolare = richiesta();
            titolare.setRemoteAddr("192.0.2.99");
            assertThat(recupero.richiediLink(corpo, titolare).getStatusCode()).isEqualTo(HttpStatus.OK);
        });
    }

    private static MockHttpServletRequest richiesta() {
        var richiesta = new MockHttpServletRequest();
        richiesta.setRemoteAddr("192.0.2.1");
        return richiesta;
    }

    private static final class OrologioMobile extends Clock {
        private Instant adesso;

        OrologioMobile(Instant inizio) {
            this.adesso = inizio;
        }

        void avanza(Duration durata) {
            adesso = adesso.plus(durata);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }

        @Override
        public Instant instant() {
            return adesso;
        }
    }
}
