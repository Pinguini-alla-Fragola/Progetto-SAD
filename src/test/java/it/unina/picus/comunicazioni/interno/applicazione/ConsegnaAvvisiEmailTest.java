package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.EsitoSpedizione;
import it.unina.picus.comunicazioni.interno.dominio.TentativiAvvisoEmail;
import it.unina.picus.utenze.api.RecapitiAccountApi;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;

/**
 * Consegna degli avvisi email senza Spring né database, con coda, posta e recapiti simulati. Il controllo periodico
 * raro sveglia la consegna anche senza nuovi accodamenti: nei test di integrazione l'intervallo è di un'ora, quindi
 * qui si chiama il metodo pianificato direttamente. Una riserva scaduta durante la spedizione non registra l'esito.
 */
@Tag("unit")
@DisplayName("Consegna degli avvisi email: controllo periodico e riserve scadute")
class ConsegnaAvvisiEmailTest {

    private static final Instant ORA = Instant.parse("2026-12-11T09:00:00Z");

    private final CodaAvvisiEmail coda = mock(CodaAvvisiEmail.class);
    private final PostaAvvisi posta = mock(PostaAvvisi.class);
    private final RecapitiAccountApi recapiti = mock(RecapitiAccountApi.class);
    private final ServizioApertureEmail aperture = mock(ServizioApertureEmail.class);
    private final SegnalazioniApi segnalazioni = mock(SegnalazioniApi.class);
    private final ConsegnaAvvisiEmail consegna = new ConsegnaAvvisiEmail(coda, recapiti, posta, aperture, segnalazioni,
            Clock.fixed(ORA, ZoneOffset.UTC));

    @AfterEach
    void chiudi() {
        consegna.chiudi();
    }

    @Test
    @DisplayName("Il controllo periodico fa partire un giro sulla coda; con la coda vuota non parte nessuna email")
    void controlloPeriodicoSvegliaLaConsegna() {
        when(coda.prenota(any(), any(), anyInt(), anyInt())).thenReturn(List.of());

        consegna.controlloPeriodico();

        verify(coda, timeout(5_000)).prenota(any(), any(), anyInt(), anyInt());
        verify(coda).chiudiEsauriti(ORA, TentativiAvvisoEmail.MASSIMO_TENTATIVI);
        verifyNoInteractions(posta);
    }

    @Test
    @DisplayName("Se la riserva è scaduta durante la spedizione l'esito non si registra e il Banco non viene avvisato")
    void riservaScaduta() {
        AvvisoPrenotato avviso = new AvvisoPrenotato(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1,
                GenereComunicazione.COMUNICAZIONE, ORA, MotivoAvvisoEmail.INVIO, UUID.randomUUID());
        when(recapiti.recapitoAttivo(avviso.destinatarioId()))
                .thenReturn(Optional.of(new Recapito("caritas@picus.test", "Caritas")));
        when(posta.spedisci(any())).thenReturn(List.of(EsitoSpedizione.INVIATA));
        when(coda.registraEsito(any(), any(), any())).thenReturn(false);

        assertThat(consegna.consegna(List.of(avviso))).as("la posta ha accettato l'avviso").isTrue();

        verify(coda).registraEsito(any(), any(), any());
        verifyNoInteractions(segnalazioni);
    }
}
