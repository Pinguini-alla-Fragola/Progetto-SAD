package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

/** Registrazione del token di Firebase dell'app sul dispositivo connesso della sessione (V81). */
public interface TokenNotificheDispositivo {

    /** Lunghezza massima di un token accettato: quelli di Firebase sono molto più corti. */
    int LUNGHEZZA_MASSIMA = 4096;

    /**
     * Registra il token del dispositivo, al posto di quello di prima. Se lo stesso token era su un altro dispositivo,
     * per esempio dopo un nuovo accesso dalla stessa app, passa a questo.
     *
     * @param dispositivoId dispositivo connesso della sessione
     * @param accountId account della sessione
     * @param token token di Firebase dell'app, non vuoto e lungo al massimo {@value #LUNGHEZZA_MASSIMA}
     * @return falso se il dispositivo non esiste più o non è dell'account
     * @throws IllegalArgumentException se il token è vuoto o troppo lungo
     */
    boolean registra(UUID dispositivoId, UUID accountId, String token);

    /**
     * Toglie il token del dispositivo: l'app non vuole più ricevere notifiche.
     *
     * @param dispositivoId dispositivo connesso della sessione
     * @param accountId account della sessione
     */
    void togli(UUID dispositivoId, UUID accountId);
}
