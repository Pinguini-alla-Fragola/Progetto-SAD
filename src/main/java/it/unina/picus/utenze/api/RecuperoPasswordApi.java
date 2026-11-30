package it.unina.picus.utenze.api;

/** Contratto di conferma della scelta della password tramite link di recupero. */
public interface RecuperoPasswordApi {

    /**
     * Imposta la nuova password con il token di recupero. Se la conferma è fornita, deve
     * coincidere con la nuova password. Una conferma diversa lascia il link utilizzabile.
     * Il successo consuma il link e invalida le sessioni aperte prima del cambio.
     *
     * @param token token ricevuto nel link di recupero
     * @param nuovaPassword password da impostare
     * @param confermaPassword conferma della nuova password, se fornita
     * @throws IllegalArgumentException se la nuova password non è valida o la conferma fornita è diversa
     * @throws IllegalStateException se il link di recupero non è utilizzabile
     */
    void conferma(String token, String nuovaPassword, String confermaPassword);
}
