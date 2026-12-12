package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Gli inviti delle OPT importate partono al commit della riga. Il controllo periodico gira una volta all'ora
 * ({@code application.properties} dei test), così il test fallisce se la consegna aspetta il controllo invece di
 * partire dopo l'importazione.
 */
@DisplayName("Inviti delle OPT importate spediti al commit, senza attendere il controllo periodico")
class InvitiOptDopoIlCommitTest extends ImportazioneOptBlackBox {

    @Test
    @DisplayName("Dopo l'importazione parte un invito per ogni nuova OPT e la coda si svuota")
    void partonoDopoLImportazione() throws Exception {
        Riga prima = nuovaRiga();
        Riga seconda = nuovaRiga();

        importa(csv(prima, seconda));

        attendiUnInvito(prima, seconda);
        attendiCodaConclusa(prima, seconda);
        assertThat(invii(List.of(prima.email(), seconda.email())))
                .as("un solo invito per ogni nuova OPT")
                .isEqualTo(Map.of(prima.email(), 1, seconda.email(), 1));
    }
}
