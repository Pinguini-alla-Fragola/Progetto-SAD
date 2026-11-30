package it.unina.picus.utenze.api;

/** Contratto di conferma della scelta della password tramite link di recupero. */
public interface RecuperoPasswordApi {

    /**
     * {@code POST /api/auth/recupera/conferma} usa CSRF e il {@code token} di recupero.
     * Il corpo indica {@code nuovaPassword} e può aggiungere {@code confermaPassword}.
     * Se i valori divergono risponde con 400 sul campo {@code confermaPassword} e il link resta utilizzabile.
     * Un link non utilizzabile riceve 410. Il successo produce 200 con messaggio e destinazione
     * {@code /login?recupero=ok}, consuma il link e invalida le sessioni aperte prima del cambio.
     */
    EsitoRecupero conferma(String token, String nuovaPassword, String confermaPassword);

    record EsitoRecupero(String messaggio, String redirect) {}
}
