package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.OrigineConferma;
import it.unina.picus.comunicazioni.interno.dominio.RiscontroLettura;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test del comando di conferma sul contratto puntuale della porta introdotto con la #194.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("#145 Servizio di conferma di ricezione")
@Tag("issue-145")
@Tag("unit")
class ServizioConfermaRicezioneTest {

    private static final Instant ORA = Instant.parse("2026-11-22T10:00:00Z");
    private static final Instant PRIMA_CONFERMA = Instant.parse("2026-11-20T08:30:00Z");

    @Mock
    private ArchivioComunicazioni riscontri;

    @Mock
    private ArchivioAvvisi notifiche;

    @Mock
    private ArchivioImpostazioneLettura impostazione;

    @Mock
    private SegnalazioniApi segnalazioni;

    private ServizioConfermaRicezione servizio;
    private final UUID comunicazione = UUID.randomUUID();

    @BeforeEach
    void crea() {
        servizio = new ServizioConfermaRicezione(riscontri, notifiche, impostazione, segnalazioni,
                Clock.fixed(ORA, ZoneOffset.UTC));
    }

    @ParameterizedTest(name = "Il destinatario {0} conferma con il pulsante per sé, con l'istante del server")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    void primaConferma(RuoloUtente ruolo) {
        var destinatario = new IdentitaAutenticata(UUID.randomUUID(), ruolo);
        when(riscontri.registraPrimaConferma(comunicazione, destinatario.accountId(), ORA, false))
                .thenReturn(Optional.of(new RiscontroLettura(ORA, false)));

        assertThat(servizio.confermaRicezione(destinatario, comunicazione, OrigineConferma.PULSANTE))
                .isEqualTo(new RiscontroLettura(ORA, false));
        verify(riscontri).registraPrimaConferma(comunicazione, destinatario.accountId(), ORA, false);
        verify(notifiche).segnaLettaComunicazione(comunicazione, destinatario.accountId(), ORA);
        // Il pulsante lo preme chi legge: vale con entrambe le scelte del Banco, che qui non si legge.
        verifyNoInteractions(impostazione);
    }

    @Test
    @DisplayName("Un ritento restituisce il riscontro della prima conferma, con il suo istante e il suo modo")
    void ritento() {
        var destinatario = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
        when(riscontri.registraPrimaConferma(comunicazione, destinatario.accountId(), ORA, false))
                .thenReturn(Optional.of(new RiscontroLettura(PRIMA_CONFERMA, true)));

        assertThat(servizio.confermaRicezione(destinatario, comunicazione, OrigineConferma.PULSANTE))
                .isEqualTo(new RiscontroLettura(PRIMA_CONFERMA, true));
    }

    @ParameterizedTest(name = "{0} senza riga di destinazione: diniego")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    void destinazioneAssente(RuoloUtente ruolo) {
        var estraneo = new IdentitaAutenticata(UUID.randomUUID(), ruolo);
        when(riscontri.registraPrimaConferma(comunicazione, estraneo.accountId(), ORA, false))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> servizio.confermaRicezione(estraneo, comunicazione, OrigineConferma.PULSANTE))
                .isInstanceOf(AccessoNegatoException.class);
        verify(riscontri).registraPrimaConferma(comunicazione, estraneo.accountId(), ORA, false);
        verifyNoInteractions(notifiche);
    }

    @Test
    @DisplayName("Il Banco non accede alla porta dei riscontri")
    void bancoNonConferma() {
        var banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

        assertThatThrownBy(() -> servizio.confermaRicezione(banco, comunicazione, OrigineConferma.APERTURA))
                .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(riscontri, notifiche, impostazione);
    }

    @Test
    @DisplayName("Senza origine la conferma non parte")
    void origineObbligatoria() {
        var destinatario = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);

        assertThatThrownBy(() -> servizio.confermaRicezione(destinatario, comunicazione, null))
                .isInstanceOf(NullPointerException.class);
        verifyNoInteractions(riscontri, notifiche, impostazione);
    }

    @Test
    @DisplayName("Con la conferma all'apertura scelta dal Banco la pagina aperta registra la conferma all'apertura")
    void confermaAllApertura() {
        var destinatario = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPERATORE);
        when(impostazione.leggiPerConferma()).thenReturn(new ImpostazioneLettura(true, 3, ORA));
        when(riscontri.registraPrimaConferma(comunicazione, destinatario.accountId(), ORA, true))
                .thenReturn(Optional.of(new RiscontroLettura(ORA, true)));

        assertThat(servizio.confermaRicezione(destinatario, comunicazione, OrigineConferma.APERTURA))
                .isEqualTo(new RiscontroLettura(ORA, true));
        verify(riscontri).registraPrimaConferma(comunicazione, destinatario.accountId(), ORA, true);
    }

    @Test
    @DisplayName("La pagina aperta prima che il Banco scegliesse il pulsante non conferma: il riscontro resta da dare")
    void aperturaDopoLaSceltaDelPulsante() {
        var destinatario = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
        conPulsante();
        when(riscontri.riscontro(comunicazione, destinatario.accountId()))
                .thenReturn(Optional.of(RiscontroLettura.NESSUNO));

        assertThatThrownBy(() -> servizio.confermaRicezione(destinatario, comunicazione, OrigineConferma.APERTURA))
                .isInstanceOf(ConfermaConPulsanteException.class);
        verify(riscontri, never()).registraPrimaConferma(any(), any(), any(), anyBoolean());
        verifyNoInteractions(notifiche, segnalazioni);
    }

    @Test
    @DisplayName("Una pagina aperta in ritardo dopo una conferma già data restituisce quella, senza cambiarla")
    void aperturaDopoLaSceltaDelPulsanteGiaConfermata() {
        var destinatario = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPERATORE);
        conPulsante();
        when(riscontri.riscontro(comunicazione, destinatario.accountId()))
                .thenReturn(Optional.of(new RiscontroLettura(PRIMA_CONFERMA, false)));

        assertThat(servizio.confermaRicezione(destinatario, comunicazione, OrigineConferma.APERTURA))
                .isEqualTo(new RiscontroLettura(PRIMA_CONFERMA, false));
        verify(riscontri, never()).registraPrimaConferma(any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("Una pagina aperta da chi non è destinatario riceve il diniego anche dopo la scelta del pulsante")
    void aperturaDiUnEstraneo() {
        var estraneo = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
        conPulsante();
        when(riscontri.riscontro(comunicazione, estraneo.accountId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servizio.confermaRicezione(estraneo, comunicazione, OrigineConferma.APERTURA))
                .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(notifiche);
    }

    private void conPulsante() {
        when(impostazione.leggiPerConferma()).thenReturn(new ImpostazioneLettura(false, 4, ORA));
    }
}
