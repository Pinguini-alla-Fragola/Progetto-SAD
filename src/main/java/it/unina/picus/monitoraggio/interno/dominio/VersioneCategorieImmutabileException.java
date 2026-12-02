package it.unina.picus.monitoraggio.interno.dominio;

/**
 * Segnala il tentativo di modificare o ripubblicare una versione di categorie non più in bozza (#246).
 * Estende {@link IllegalStateException}: il livello web la traduce in {@code 409}.
 */
public class VersioneCategorieImmutabileException extends IllegalStateException {

    /**
     * Crea l'eccezione per una versione già pubblicata o legacy.
     *
     * @param message messaggio controllato esposto al chiamante
     */
    public VersioneCategorieImmutabileException(String message) {
        super(message);
    }
}
