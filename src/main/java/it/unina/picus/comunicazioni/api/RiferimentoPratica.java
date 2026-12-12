package it.unina.picus.comunicazioni.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Riferimenti della pratica conservati nella notifica: bastano per riconoscerla e aprirla, senza dati degli assistiti.
 *
 * @param richiestaId identificativo della pratica
 * @param nomeMisura nome della misura richiesta, se noto
 * @param comuneCodice codice del comune della pratica, se noto
 * @param appuntamentoIl data e ora dell'appuntamento di cui parla la notifica (proposta, assenso o accordo), se c'è
 */
public record RiferimentoPratica(UUID richiestaId, String nomeMisura, String comuneCodice, Instant appuntamentoIl) {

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

    /**
     * Riferimenti di una notifica che non parla di un appuntamento.
     *
     * @param richiestaId identificativo della pratica
     * @param nomeMisura nome della misura richiesta, se noto
     * @param comuneCodice codice del comune della pratica, se noto
     */
    public RiferimentoPratica(UUID richiestaId, String nomeMisura, String comuneCodice) {
        this(richiestaId, nomeMisura, comuneCodice, null);
    }

    /**
     * Gli stessi riferimenti con la data dell'appuntamento di cui parla la notifica.
     *
     * @param appuntamento data e ora proposta, accettata o concordata
     * @return riferimenti con l'appuntamento
     */
    public RiferimentoPratica conAppuntamento(Instant appuntamento) {
        return new RiferimentoPratica(richiestaId, nomeMisura, comuneCodice, appuntamento);
    }
}
