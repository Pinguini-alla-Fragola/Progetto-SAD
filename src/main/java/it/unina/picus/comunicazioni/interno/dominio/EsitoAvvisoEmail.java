package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * Stato da registrare dopo un tentativo di spedizione e, solo se l'avviso resta in coda, quando riprovarlo.
 *
 * @param stato nuovo stato dell'avviso
 * @param prossimoTentativo istante da cui riprovare, presente solo per un avviso ancora in coda
 */
public record EsitoAvvisoEmail(StatoAvvisoEmail stato, Instant prossimoTentativo) {

    public EsitoAvvisoEmail {
        Objects.requireNonNull(stato, "stato");
        if ((stato == StatoAvvisoEmail.IN_CODA) != (prossimoTentativo != null)) {
            throw new IllegalArgumentException("Solo un avviso in coda ha un prossimo tentativo");
        }
    }

    /**
     * Esito che chiude l'avviso: nessun altro tentativo automatico.
     *
     * @param stato stato finale
     * @return l'esito senza prossimo tentativo
     */
    public static EsitoAvvisoEmail definitivo(StatoAvvisoEmail stato) {
        return new EsitoAvvisoEmail(stato, null);
    }
}
