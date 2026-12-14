package it.unina.picus.registro.api;

import java.time.Instant;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Annotazione diretta nel registro delle operazioni, per i comandi che il filtro del registro non vede nel percorso:
 * gli strumenti degli assistenti AI arrivano tutti sullo stesso {@code POST /mcp} e si riconoscono dal corpo. Il codice
 * dell'operazione va dichiarato come gli altri con {@link it.unina.picus.shared.operazioni.OperazioniTracciate}, così il
 * Banco ne vede il nome. Come per le altre voci: solo identificativi, mai contenuti.
 */
public interface AnnotazioniApi {

    /**
     * Aggiunge una voce al registro, fuori dalla transazione di chi chiama. Un errore di scrittura resta nel log.
     *
     * @param istante istante dell'operazione
     * @param operazione codice dichiarato dell'operazione
     * @param stato stato HTTP equivalente all'esito: 2xx riuscita, 401/403/429 negata, 409 conflitto, altri 4xx dati
     *              non validi, 5xx errore
     * @param accountId account che ha eseguito l'operazione
     * @param ruolo ruolo dell'account
     * @param indirizzoIp indirizzo del client; {@code null} se non noto
     * @param risorsa identificativo della risorsa (lettere, cifre, {@code _} e {@code -}); {@code null} per nessuna
     */
    void annota(Instant istante, String operazione, int stato, UUID accountId, RuoloUtente ruolo, String indirizzoIp,
            String risorsa);
}
