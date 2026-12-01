package it.unina.picus.monitoraggio.interno.dominio;

import java.io.Serial;
import java.util.List;

/** Segnala che la versione da assegnare non include tutte le voci già dichiarate nel trimestre. */
public final class ConfigurazioneTrimestreIncompatibileException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crea il conflitto con i codici che la versione deve includere.
     *
     * @param codiciMancanti voci dichiarate assenti dalla versione
     */
    public ConfigurazioneTrimestreIncompatibileException(List<String> codiciMancanti) {
        super("La versione non include le voci già dichiarate nel trimestre: "
                + String.join(", ", codiciMancanti) + ".");
    }
}
