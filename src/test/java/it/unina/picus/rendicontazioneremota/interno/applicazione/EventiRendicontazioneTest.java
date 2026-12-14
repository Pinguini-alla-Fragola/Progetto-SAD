package it.unina.picus.rendicontazioneremota.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.CambioTrimestre;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.FigureCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.Ignorato;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.RegoleCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.SchedaCambiata;
import it.unina.picus.rendicontazioneremota.interno.dominio.MessaggiRicevuti;
import it.unina.picus.utenze.api.RuoloUtente;

/** I segnali hanno gli stessi destinatari di quelli del modulo monitoraggio locale ({@code SegnaliMonitoraggio}). */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Eventi del servizio della rendicontazione: segnali e notifiche")
class EventiRendicontazioneTest {

    private static final Instant ORA = Instant.parse("2026-12-12T01:00:00Z");
    private static final UUID MESSAGGIO = UUID.fromString("00000000-0000-0000-0000-00000000aaaa");

    @Mock
    private MessaggiRicevuti ricevuti;
    @Mock
    private SegnalazioniApi segnalazioni;
    @Mock
    private NotificheMonitoraggioApi notifiche;

    private EventiRendicontazione eventi;

    @BeforeEach
    void prepara() {
        eventi = new EventiRendicontazione(ricevuti, segnalazioni, notifiche, Clock.fixed(ORA, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Scheda inviata o rettificata: rileggono il Banco e l'autore")
    void scheda() {
        when(ricevuti.primaVolta(MESSAGGIO, ORA)).thenReturn(true);
        UUID scheda = UUID.randomUUID();
        UUID autore = UUID.randomUUID();

        assertThat(eventi.elabora(MESSAGGIO, new SchedaCambiata(scheda, autore))).isTrue();

        verify(segnalazioni).segnala(Argomento.MONITORAGGIO, scheda,
                new Destinatari(EnumSet.of(RuoloUtente.BANCO), Set.of(autore)));
    }

    @Test
    @DisplayName("Regole cambiate: impostazioni al Banco, monitoraggio a chi compila quel tipo di scheda")
    void regole() {
        when(ricevuti.primaVolta(MESSAGGIO, ORA)).thenReturn(true);

        eventi.elabora(MESSAGGIO, new RegoleCambiate(RuoloUtente.OPT));

        verify(segnalazioni).segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
        verify(segnalazioni).segnala(Argomento.MONITORAGGIO, null, Destinatari.ruolo(RuoloUtente.OPT));
    }

    @Test
    @DisplayName("Figure cambiate: impostazioni al Banco, monitoraggio al Banco e agli operatori")
    void figure() {
        when(ricevuti.primaVolta(MESSAGGIO, ORA)).thenReturn(true);

        eventi.elabora(MESSAGGIO, new FigureCambiate());

        verify(segnalazioni).segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
        verify(segnalazioni).segnala(Argomento.MONITORAGGIO, null,
                Destinatari.ruolo(RuoloUtente.BANCO).e(Destinatari.ruolo(RuoloUtente.OPERATORE)));
    }

    @Test
    @DisplayName("Passaggio del trimestre: notifica del Banco con il suo progressivo")
    void trimestre() {
        when(ricevuti.primaVolta(MESSAGGIO, ORA)).thenReturn(true);

        eventi.elabora(MESSAGGIO, new CambioTrimestre(PassaggioTrimestre.RIAPERTO, 2026, 3, 2));

        verify(notifiche).notificaPassaggioTrimestre(PassaggioTrimestre.RIAPERTO, 2026, 3, 2);
        verifyNoInteractions(segnalazioni);
    }

    @Test
    @DisplayName("Un messaggio già elaborato non produce segnali né notifiche")
    void ripetuto() {
        when(ricevuti.primaVolta(MESSAGGIO, ORA)).thenReturn(false);

        assertThat(eventi.elabora(MESSAGGIO, new CambioTrimestre(PassaggioTrimestre.COMPLETATO, 2026, 3, 1)))
                .isFalse();

        verify(notifiche, never()).notificaPassaggioTrimestre(any(), anyInt(), anyInt(), anyInt());
        verifyNoInteractions(segnalazioni);
    }

    @Test
    @DisplayName("Un tipo sconosciuto si segna come elaborato e non fa altro")
    void ignorato() {
        when(ricevuti.primaVolta(MESSAGGIO, ORA)).thenReturn(true);

        assertThat(eventi.elabora(MESSAGGIO, new Ignorato("AccountAggiornato"))).isTrue();

        verifyNoInteractions(segnalazioni, notifiche);
    }
}
