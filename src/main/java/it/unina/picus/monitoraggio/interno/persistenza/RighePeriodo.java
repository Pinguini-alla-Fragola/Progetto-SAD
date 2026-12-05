package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import jakarta.persistence.Tuple;

/** Lettura del periodo dalle righe con le colonne {@code anno} e {@code trimestre}. */
final class RighePeriodo {

    private RighePeriodo() {
    }

    static Trimestre periodo(Tuple riga) {
        return new Trimestre(riga.get("anno", Integer.class), riga.get("trimestre", Integer.class));
    }
}
