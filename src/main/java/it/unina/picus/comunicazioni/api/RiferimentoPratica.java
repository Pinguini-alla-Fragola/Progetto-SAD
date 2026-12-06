package it.unina.picus.comunicazioni.api;

import java.util.UUID;

/**
 * Riferimenti della pratica conservati nella notifica: bastano per riconoscerla e aprirla, senza dati degli assistiti.
 *
 * @param richiestaId identificativo della pratica
 * @param nomeMisura nome della misura richiesta, se noto
 * @param comuneCodice codice del comune della pratica, se noto
 */
public record RiferimentoPratica(UUID richiestaId, String nomeMisura, String comuneCodice) {

    /**
     * Controlla che la pratica sia indicata.
     *
     * @throws IllegalArgumentException se manca l'identificativo della pratica
     */
    public RiferimentoPratica {
        if (richiestaId == null) {
            throw new IllegalArgumentException("Pratica della notifica obbligatoria");
        }
    }
}
