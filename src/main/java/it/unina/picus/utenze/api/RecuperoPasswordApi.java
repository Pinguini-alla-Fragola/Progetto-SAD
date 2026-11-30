package it.unina.picus.utenze.api;

/** Contratto di conferma della scelta della password tramite link di recupero. */
public interface RecuperoPasswordApi {

    /**
     * {@code POST /api/auth/recupera/conferma} usa CSRF e il {@code token} di recupero.
     * Il corpo indica {@code nuovaPassword} e può aggiungere {@code confermaPassword}.
     * Se i valori divergono risponde con 400 sul campo {@code confermaPassword} e il link resta utilizzabile.
     * Un link non utilizzabile riceve 410. Il successo produce 200 con messaggio e destinazione
     * {@code /login?recupero=ok}, consuma il link e invalida le sessioni aperte prima del cambio.
     *
     * @param token token ricevuto nel link di recupero
     * @param nuovaPassword password da impostare
     * @param confermaPassword conferma della nuova password, se fornita
     * @return esito positivo con destinazione per tornare al login
     */
    EsitoRecupero conferma(String token, String nuovaPassword, String confermaPassword);

    /**
     * Esito della conferma del cambio di password.
     *
     * @param messaggio conferma leggibile del cambio password
     * @param redirect percorso della pagina di accesso con la conferma del recupero
     */
    record EsitoRecupero(String messaggio, String redirect) {}
}
