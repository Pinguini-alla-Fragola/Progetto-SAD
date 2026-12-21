package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.agenti.interno.dominio.ImpostazioneConferma;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.agenti.interno.dominio.ModalitaConferma;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@DisplayName("Assistenti AI: la copia delle impostazioni del Banco")
@Tag("unit")
@Tag("task-603")
class ServizioImpostazioniAssistentiTest {

    private static final Instant ADESSO = Instant.parse("2026-12-13T09:00:00Z");
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    private final ArchivioAssistenti archivio = mock(ArchivioAssistenti.class);
    private final ServizioImpostazioniAssistenti impostazioni = new ServizioImpostazioniAssistenti(archivio,
            mock(SegnalazioniApi.class), Clock.fixed(ADESSO, ZoneOffset.UTC));

    @BeforeEach
    void prepara() {
        when(archivio.ruoli()).thenReturn(ruolo(true));
        when(archivio.domini()).thenReturn(List.of());
        when(archivio.conferma()).thenReturn(new ImpostazioneConferma(ModalitaConferma.CHAT, 0, null));
        when(archivio.aggiornaRuolo(any(), anyBoolean(), anyLong(), any(), any())).thenReturn(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void chiudi() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    @DisplayName("Una lettura tra la modifica e il commit non conserva il valore vecchio dopo il commit")
    void letturaPrimaDelCommit() {
        impostazioni.aggiornaRuolo(BANCO, RuoloUtente.OPT, false, 0);
        assertThat(impostazioni.attivi(RuoloUtente.OPT)).as("prima del commit si legge il valore salvato").isTrue();

        commit();

        assertThat(impostazioni.attivi(RuoloUtente.OPT)).isFalse();
    }

    @Test
    @DisplayName("Una lettura iniziata prima del commit e finita dopo non rimette in memoria il valore vecchio")
    void letturaACavalloDelCommit() {
        impostazioni.aggiornaRuolo(BANCO, RuoloUtente.OPT, false, 0);
        when(archivio.domini()).thenAnswer(chiamata -> {
            commit();
            return List.of();
        }).thenReturn(List.of());

        impostazioni.attivi(RuoloUtente.OPT);

        assertThat(impostazioni.attivi(RuoloUtente.OPT)).isFalse();
    }

    private void commit() {
        when(archivio.ruoli()).thenReturn(ruolo(false));
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private static List<ImpostazioneRuolo> ruolo(boolean attivi) {
        return List.of(new ImpostazioneRuolo(RuoloUtente.OPT, attivi, 0, null));
    }
}
