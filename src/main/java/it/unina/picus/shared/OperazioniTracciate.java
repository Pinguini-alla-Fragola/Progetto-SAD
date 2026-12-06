package it.unina.picus.shared;

import java.util.List;

/**
 * Comandi HTTP di un modulo che il registro delle operazioni annota. Ogni modulo dichiara i propri percorsi in un suo
 * componente, come fa per i ruoli con {@link RegoleHttpModulo}: il registro li raccoglie senza conoscerne gli URL.
 * Le semplici consultazioni non si dichiarano.
 */
public interface OperazioniTracciate {

    /** @return comandi tracciati del modulo */
    List<OperazioneTracciata> operazioni();
}
