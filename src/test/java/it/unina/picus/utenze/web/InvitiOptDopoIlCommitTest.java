package it.unina.picus.utenze.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * Gli inviti delle OPT importate partono al commit della riga. Il controllo periodico è spostato a un'ora, così il
 * test fallisce se la consegna aspetta il controllo invece di partire dopo l'importazione.
 */
@TestPropertySource(properties = "picus.utenze.importazione.intervallo-consegna-inviti=PT1H")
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
        assertEquals(Map.of(prima.email(), 1, seconda.email(), 1), invii(List.of(prima.email(), seconda.email())),
                "un solo invito per ogni nuova OPT");
    }
}
