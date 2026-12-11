package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.AvvisoDispositivo;
import it.unina.picus.comunicazioni.interno.dominio.CodaNotificheDispositivi;
import it.unina.picus.comunicazioni.interno.dominio.NotificaDaInviare;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche.EsitoInvio;
import it.unina.picus.utenze.api.DispositiviNotificheApi;
import it.unina.picus.utenze.api.DispositiviNotificheApi.Destinatario;
import it.unina.picus.utenze.api.RuoloUtente;

/*
Giro di invio delle notifiche ai dispositivi, senza database e senza Firebase. Tecniche: classi di equivalenza sulle
notifiche prese (notificabile e no, letta e no, recente e no) e sugli esiti di Firebase; valori limite sulla
validità e sul lotto del giro.
*/
@Tag("unit")
@DisplayName("Invio delle notifiche ai dispositivi")
class InvioNotificheDispositiviTest {

    private static final Instant ORA = Instant.parse("2026-12-11T17:00:00Z");
    private static final Duration VALIDITA = Duration.ofHours(1);

    private final CodaNotificheDispositivi coda = mock(CodaNotificheDispositivi.class);
    private final DispositiviNotificheApi dispositivi = mock(DispositiviNotificheApi.class);
    private final PostinoNotifiche postino = mock(PostinoNotifiche.class);
    private final UUID destinatario = UUID.randomUUID();
    private InvioNotificheDispositivi invio;

    @BeforeEach
    void prepara() {
        invio = new InvioNotificheDispositivi(coda, dispositivi, postino, Clock.fixed(ORA, ZoneOffset.UTC), VALIDITA);
        when(dispositivi.destinatario(destinatario))
                .thenReturn(Optional.of(new Destinatario(RuoloUtente.OPT, List.of("tel-1", "tel-2"))));
        when(postino.invia(anyString(), any())).thenReturn(EsitoInvio.INVIATO);
    }

    @Test
    @DisplayName("Una notifica nuova parte verso ogni dispositivo del destinatario con titolo e pagina")
    void inviaAOgniDispositivo() {
        NotificaDaInviare notifica = notifica(TipoAvviso.ACCORDO_CONFERMATO, false, ORA.minusSeconds(2));
        when(coda.prendi(InvioNotificheDispositivi.NOTIFICHE_PER_GIRO)).thenReturn(List.of(notifica));

        boolean altre = invio.inviaNuove();

        ArgumentCaptor<AvvisoDispositivo> avviso = ArgumentCaptor.forClass(AvvisoDispositivo.class);
        verify(postino).invia(eq("tel-1"), avviso.capture());
        verify(postino).invia(eq("tel-2"), any());
        assertThat(avviso.getValue().titolo()).isEqualTo("Accordo confermato");
        assertThat(avviso.getValue().indirizzo()).isEqualTo("/richieste/" + notifica.richiestaId());
        assertThat(avviso.getValue().scadenza()).isEqualTo(notifica.registrataIl().plus(VALIDITA));
        assertThat(altre).isFalse();
    }

    @Test
    @DisplayName("Avvisi che non sono notifiche, notifiche già lette e notifiche oltre la validità non partono")
    void scartate() {
        when(coda.prendi(InvioNotificheDispositivi.NOTIFICHE_PER_GIRO)).thenReturn(List.of(
                notifica(TipoAvviso.RISPOSTA_TARDIVA, false, ORA),
                notifica(TipoAvviso.ACCORDO_CONFERMATO, true, ORA),
                notifica(TipoAvviso.ACCORDO_CONFERMATO, false, ORA.minus(VALIDITA))));

        invio.inviaNuove();

        verifyNoInteractions(postino);
    }

    @Test
    @DisplayName("Appena dentro la validità la notifica parte ancora")
    void limiteValidita() {
        when(coda.prendi(InvioNotificheDispositivi.NOTIFICHE_PER_GIRO)).thenReturn(List.of(
                notifica(TipoAvviso.RICHIESTA_ANNULLATA, false, ORA.minus(VALIDITA).plusMillis(1))));

        invio.inviaNuove();

        verify(postino).invia(eq("tel-1"), any());
    }

    @Test
    @DisplayName("Senza dispositivi del destinatario non parte nulla")
    void senzaDispositivi() {
        UUID altro = UUID.randomUUID();
        when(dispositivi.destinatario(altro)).thenReturn(Optional.empty());
        when(coda.prendi(InvioNotificheDispositivi.NOTIFICHE_PER_GIRO)).thenReturn(List.of(
                new NotificaDaInviare(UUID.randomUUID(), altro, TipoAvviso.COMUNICAZIONE_RICEVUTA, ORA, false, null,
                        null, UUID.randomUUID(), null, null)));

        invio.inviaNuove();

        verifyNoInteractions(postino);
    }

    @Test
    @DisplayName("Il token che Firebase non riconosce più si dimentica; gli altri esiti no")
    void tokenNonValido() {
        when(postino.invia(eq("tel-1"), any())).thenReturn(EsitoInvio.TOKEN_NON_VALIDO);
        when(postino.invia(eq("tel-2"), any())).thenReturn(EsitoInvio.NON_RIUSCITO);
        when(coda.prendi(InvioNotificheDispositivi.NOTIFICHE_PER_GIRO))
                .thenReturn(List.of(notifica(TipoAvviso.PROPOSTA_APPUNTAMENTO, false, ORA)));

        invio.inviaNuove();

        verify(dispositivi).dimenticaToken("tel-1");
        verify(dispositivi, never()).dimenticaToken("tel-2");
    }

    @Test
    @DisplayName("Un giro pieno chiede subito il successivo, uno incompleto no")
    void giroPieno() {
        List<NotificaDaInviare> piene = IntStream.range(0, InvioNotificheDispositivi.NOTIFICHE_PER_GIRO)
                .mapToObj(i -> notifica(TipoAvviso.RISPOSTA_TARDIVA, false, ORA)).toList();
        when(coda.prendi(InvioNotificheDispositivi.NOTIFICHE_PER_GIRO)).thenReturn(piene, List.of());

        assertThat(invio.inviaNuove()).isTrue();
        assertThat(invio.inviaNuove()).isFalse();
    }

    private NotificaDaInviare notifica(TipoAvviso tipo, boolean letta, Instant registrata) {
        return new NotificaDaInviare(UUID.randomUUID(), destinatario, tipo, registrata, letta, UUID.randomUUID(),
                null, null, null, null);
    }
}
