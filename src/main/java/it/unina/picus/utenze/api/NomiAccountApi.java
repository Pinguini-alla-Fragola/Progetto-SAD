package it.unina.picus.utenze.api;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Fornisce i nomi degli account già individuati dai casi d'uso degli altri moduli. */
public interface NomiAccountApi {

    /**
     * Legge in blocco il nome visualizzato degli account indicati, anche se revocati.
     *
     * @param accountIds identificativi degli account da consultare
     * @return nomi per identificativo, senza voci per gli account sconosciuti
     */
    Map<UUID, String> nomiVisualizzati(Set<UUID> accountIds);

    /**
     * Cerca gli account di un ruolo, anche revocati, il cui nome visualizzato contiene la parola indicata, senza
     * distinguere maiuscole e accenti: serve agli elenchi degli altri moduli che registrano solo l'identificativo.
     *
     * @param parola una parola del testo cercato, non vuota
     * @param ruolo ruolo degli account cercati
     * @return identificativi degli account trovati, eventualmente nessuno
     */
    Set<UUID> cercaPerNome(String parola, RuoloUtente ruolo);
}
