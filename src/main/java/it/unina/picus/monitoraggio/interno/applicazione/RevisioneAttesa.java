package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.Map;

import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;

/** Controllo comune della revisione che la pagina rimanda quando salva le regole delle rettifiche o le figure. */
final class RevisioneAttesa {

    /** Messaggio per una revisione negativa, anche quando il campo non è un numero. */
    static final String NON_NEGATIVA = "Indica una revisione non negativa.";

    private RevisioneAttesa() {
    }

    /**
     * Una richiesta senza revisione viene da una pagina aperta prima che la revisione diventasse obbligatoria: non è
     * un dato da correggere ma una vista da ricaricare, quindi la risposta è un conflitto. Così chi ha letto valori
     * nel frattempo cambiati da un altro utente non li sovrascrive in silenzio.
     *
     * @param attesa revisione ricevuta, o {@code null}
     * @param nonValida messaggio per una revisione negativa
     * @return la revisione da confrontare con quella salvata
     */
    static long verifica(Long attesa, String nonValida) {
        if (attesa == null) {
            throw new ConflittoMonitoraggioException(
                    "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.");
        }
        if (attesa < 0) {
            throw new DatiSchedaNonValidiException(nonValida,
                    Map.of("versioneRecord", NON_NEGATIVA));
        }
        return attesa;
    }
}
