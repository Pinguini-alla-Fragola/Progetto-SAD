package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Conferma dell'identità con una passkey dell'account già autenticato, per esempio prima di aprire le impostazioni
 * del Banco. A differenza dell'accesso, il dispositivo propone soltanto le passkey dell'account della sessione.
 */
public interface ConfermaPasskey {

    /**
     * Dice se l'account può confermare la propria identità con una passkey.
     *
     * @param accountId account della sessione
     * @return se l'account ha almeno una passkey registrata
     */
    boolean disponibile(UUID accountId);

    /**
     * Avvia la conferma: le opzioni per il browser elencano solo le passkey dell'account.
     *
     * @param identita account della sessione
     * @return sfida da conservare nella sessione; al browser vanno le sue opzioni
     * @throws PasskeyException con motivo {@code NON_TROVATA} se l'account non ha passkey
     */
    SfidaPasskey avviaConferma(IdentitaAutenticata identita);

    /**
     * Conclude la conferma con la risposta del dispositivo.
     *
     * @param identita account della sessione
     * @param sfida sfida conservata nella sessione, se presente
     * @param risposta risposta del browser, in JSON
     * @throws PasskeyException con motivo {@code ACCESSO_NON_RIUSCITO} per qualunque causa: sfida assente, scaduta o
     *         di un altro account, passkey non valida o di un altro account, account non attivo
     */
    void concludiConferma(IdentitaAutenticata identita, SfidaPasskey sfida, String risposta);
}
