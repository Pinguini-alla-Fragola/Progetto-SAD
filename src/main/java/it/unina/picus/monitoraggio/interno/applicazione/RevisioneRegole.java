package it.unina.picus.monitoraggio.interno.applicazione;

import java.util.Map;

import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;

/**
 * Revisione che il Banco rimanda quando salva una configurazione: chi ha letto valori nel frattempo cambiati da un
 * altro utente riceve un conflitto invece di sovrascriverli in silenzio.
 */
final class RevisioneRegole {

    private static final String REVISIONE_NON_NEGATIVA = "Indica una revisione non negativa.";

    private RevisioneRegole() {}

    /**
     * Una richiesta senza revisione viene da una pagina aperta prima che la revisione diventasse obbligatoria: non è
     * un dato da correggere ma una vista da ricaricare, quindi la risposta è un conflitto.
     *
     * @param attesa revisione letta dal client
     * @param messaggioNegativa messaggio per una revisione negativa
     * @return la revisione, presente e non negativa
     * @throws ConflittoMonitoraggioException se la revisione manca
     * @throws DatiSchedaNonValidiException se la revisione è negativa
     */
    static long attesa(Long attesa, String messaggioNegativa) {
        if (attesa == null) {
            throw new ConflittoMonitoraggioException(
                    "La pagina è stata aperta prima di un aggiornamento. Ricaricala e ripeti l'operazione.");
        }
        if (attesa < 0) {
            throw new DatiSchedaNonValidiException(messaggioNegativa, Map.of("versioneRecord", REVISIONE_NON_NEGATIVA));
        }
        return attesa;
    }
}
