package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioImpostazioneLettura;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneLettura;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Impostazione della conferma di lettura con archivio e segnali simulati: solo il Banco la legge e la cambia, dalla
 * revisione letta, con l'istante del server; le altre schede del Banco ricevono il segnale delle impostazioni.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Impostazione della conferma di lettura: servizio")
class ServizioImpostazioneLetturaTest {

    private static final Instant ORA = Instant.parse("2026-12-12T07:00:00Z");

    @Mock
    private ArchivioImpostazioneLettura archivio;

    @Mock
    private SegnalazioniApi segnalazioni;

    private ServizioImpostazioneLettura servizio;
    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    @BeforeEach
    void crea() {
        servizio = new ServizioImpostazioneLettura(archivio, segnalazioni, Clock.fixed(ORA, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Il Banco la cambia con il proprio account e l'istante del server; il Banco riceve il segnale")
    void aggiorna() {
        when(archivio.aggiorna(true, 3, banco.accountId(), ORA)).thenReturn(true);

        servizio.aggiorna(banco, true, 3);

        verify(segnalazioni).segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
    }

    @Test
    @DisplayName("Una revisione superata non cambia nulla e non manda segnali")
    void revisioneSuperata() {
        when(archivio.aggiorna(false, 0, banco.accountId(), ORA)).thenReturn(false);

        assertThatThrownBy(() -> servizio.aggiorna(banco, false, 0))
                .isInstanceOf(ImpostazioneLetturaCambiataException.class);
        verifyNoInteractions(segnalazioni);
    }

    @Test
    @DisplayName("Il Banco la legge; la pagina della comunicazione chiede solo se la conferma è all'apertura")
    void leggi() {
        ImpostazioneLettura letta = new ImpostazioneLettura(true, 2, ORA);
        when(archivio.leggi()).thenReturn(letta);

        assertThat(servizio.leggi(banco)).isEqualTo(letta);
        assertThat(servizio.confermaAllApertura()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = RuoloUtente.class, names = "BANCO", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Gli altri ruoli non la leggono e non la cambiano")
    void soloIlBanco(RuoloUtente ruolo) {
        IdentitaAutenticata altro = new IdentitaAutenticata(UUID.randomUUID(), ruolo);

        assertThatThrownBy(() -> servizio.leggi(altro)).isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.aggiorna(altro, true, 0)).isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(archivio, segnalazioni);
    }
}
