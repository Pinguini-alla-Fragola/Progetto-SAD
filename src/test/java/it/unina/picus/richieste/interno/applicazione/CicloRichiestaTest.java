package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

@Tag("unit")
@DisplayName("Gruppi di stati del ciclo di vita")
class CicloRichiestaTest {
    private final CicloRichiesta ciclo = new CicloRichiesta();

    @Test
    void ogniStatoEApertoOppureEsito() {
        assertThat(ciclo.aperti()).containsExactlyInAnyOrder(StatoRichiesta.CREATA, StatoRichiesta.PRESA_IN_CARICO,
                StatoRichiesta.IN_PROGRAMMAZIONE);
        assertThat(ciclo.esiti()).containsExactlyInAnyOrder(StatoRichiesta.CONFERMATA, StatoRichiesta.RIFIUTATA,
                StatoRichiesta.ANNULLATA);
    }
}
