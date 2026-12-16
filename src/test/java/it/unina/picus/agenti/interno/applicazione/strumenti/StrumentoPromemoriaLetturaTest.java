package it.unina.picus.agenti.interno.applicazione.strumenti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.agenti.interno.applicazione.AzioneRespintaException;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.comunicazioni.api.AzioniComunicazioniApi;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@Tag("unit")
@Tag("task-611")
class StrumentoPromemoriaLetturaTest {

    @Test
    @DisplayName("Se la comunicazione scompare tra lettura e invio, il promemoria fallisce con 404")
    void comunicazioneRimossa() {
        var banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
        var comunicazione = UUID.randomUUID();
        var azioni = mock(AzioniComunicazioniApi.class);
        when(azioni.ricordaLettura(banco, comunicazione)).thenThrow(new NoSuchElementException("dato riservato"));
        var strumento = new StrumentoPromemoriaLettura(mock(LettureComunicazioniApi.class), azioni,
                mock(PreparazioneAzioni.class), mock(Riferimenti.class));
        var azione = new AzionePreparata(UUID.randomUUID(), banco.accountId(), banco.ruolo(), "c1",
                TipoAzione.PROMEMORIA_LETTURA, Map.of("comunicazione", comunicazione.toString()),
                Instant.EPOCH, Instant.EPOCH.plus(AzionePreparata.DURATA), StatoAzione.IN_ATTESA, null, null);

        assertThatThrownBy(() -> strumento.esegui(banco, azione, Map.of()))
                .isInstanceOfSatisfying(AzioneRespintaException.class, errore -> assertThat(errore.stato()).isEqualTo(404))
                .hasMessage("Promemoria non inviato. La comunicazione non esiste più.");
    }
}
