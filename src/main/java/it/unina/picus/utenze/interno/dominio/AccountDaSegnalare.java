package it.unina.picus.utenze.interno.dominio;

import java.util.UUID;

/** Porta con cui la persistenza segnala gli account cambiati in una transazione, da annunciare ai servizi esterni. */
public interface AccountDaSegnalare {

    /**
     * Segna un account cambiato nella transazione corrente. Fuori da una transazione non fa nulla.
     *
     * @param accountId account cambiato
     */
    void segna(UUID accountId);

    /** Pubblica gli account segnati, una volta sola ciascuno: da chiamare appena prima del commit. */
    void pubblicaSegnati();
}
