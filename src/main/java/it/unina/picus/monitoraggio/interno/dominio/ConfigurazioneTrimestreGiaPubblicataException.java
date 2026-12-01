package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Segnala che il trimestre ha già una versione assegnata per il tracciato (#246).
 * Estende {@link IllegalStateException}: il livello web la traduce in {@code 409}.
 */
public class ConfigurazioneTrimestreGiaPubblicataException extends IllegalStateException {

    /**
     * Crea l'eccezione per un trimestre già configurato.
     *
     * @param message messaggio controllato esposto al chiamante
     */
    public ConfigurazioneTrimestreGiaPubblicataException(String message) {
        super(message);
    }

    /**
     * Crea l'eccezione per un trimestre configurato da una richiesta concorrente.
     *
     * @param message messaggio controllato esposto al chiamante
     * @param cause violazione del vincolo rilevata dal database
     */
    public ConfigurazioneTrimestreGiaPubblicataException(String message, Throwable cause) {
        super(message, cause);
    }
}
