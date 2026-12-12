package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.io.IOException;
import java.time.Duration;

/** Collegamento HTTP con il servizio della rendicontazione. */
public interface ServizioRendicontazione {

    /**
     * Invia la richiesta e restituisce la risposta appena arrivano le intestazioni; il corpo si legge dopo.
     *
     * @param richiesta richiesta con le intestazioni già scelte
     * @param attesaLettura attesa massima di ogni lettura, dalle intestazioni all'ultimo byte del corpo
     * @return risposta del servizio, qualunque sia il suo stato
     * @throws IOException se il servizio non si raggiunge o non risponde in tempo
     */
    RispostaInoltrata invia(RichiestaInoltrata richiesta, Duration attesaLettura) throws IOException;

    /** {@return se il servizio si dichiara pronto: processo e base dati in funzione} */
    boolean pronto();
}
