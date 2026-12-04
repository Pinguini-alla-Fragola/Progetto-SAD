package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Arrays;
import java.util.Objects;

import it.unina.picus.monitoraggio.api.DatiMonitoraggioNonValidiException;

/** Tracciato di monitoraggio gestito con versioni immutabili per trimestre (#181, #41, #172). */
public enum TracciatoMonitoraggio {
    /** Tracciato della scheda personale degli operatori del Banco. */
    TM_OP_01("TM-OP-01"),
    /** Tracciato dei conteggi trimestrali delle Organizzazioni Partner Territoriali. */
    TM_OPT_01("TM-OPT-01");

    private final String codice;

    TracciatoMonitoraggio(String codice) {
        this.codice = codice;
    }

    /** {@return codice testuale ufficiale del tracciato} */
    public String codice() {
        return codice;
    }

    /**
     * Risolve il tracciato dal codice ufficiale ({@code TM-OP-01} o {@code TM-OPT-01}).
     *
     * @param codice codice testuale del tracciato
     * @return tracciato corrispondente
     * @throws IllegalArgumentException se il codice è sconosciuto o mancante
     */
    public static TracciatoMonitoraggio daCodice(String codice) {
        if (codice == null) {
            throw new DatiMonitoraggioNonValidiException("Il tracciato è obbligatorio");
        }
        String normalizzato = codice.trim();
        return Arrays.stream(values())
                .filter(v -> Objects.equals(v.codice, normalizzato))
                .findFirst()
                .orElseThrow(() -> new DatiMonitoraggioNonValidiException("Tracciato non valido: " + normalizzato));
    }
}
