package it.unina.picus.registro.interno.dominio;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Criteri di consultazione del registro; ogni criterio {@code null} non filtra.
 *
 * @param dal primo istante compreso
 * @param al primo istante escluso
 * @param operazioni codici delle operazioni ammesse; un insieme vuoto non trova nulla
 * @param esiti esiti ammessi; un insieme vuoto non trova nulla
 * @param ruolo ruolo dell'account
 * @param accountId account che ha eseguito l'operazione
 */
public record FiltroRegistro(Instant dal, Instant al, Set<String> operazioni, Set<EsitoOperazione> esiti,
        RuoloUtente ruolo, UUID accountId) {

    /** Nessun filtro: tutto il registro. */
    public static final FiltroRegistro TUTTO = new FiltroRegistro(null, null, null, null, null, null);

    public FiltroRegistro {
        operazioni = operazioni == null ? null : Set.copyOf(operazioni);
        esiti = esiti == null ? null : Set.copyOf(esiti);
    }

    /** @return {@code true} se nessuna voce può rispettare i criteri */
    public boolean impossibile() {
        boolean periodoVuoto = dal != null && al != null && !dal.isBefore(al);
        return periodoVuoto || (operazioni != null && operazioni.isEmpty()) || (esiti != null && esiti.isEmpty());
    }
}
