package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.DichiarazioniTracciato;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Conteggi trimestrali delle OPT (TM-OPT-01) già dichiarati. */
@Repository
@Profile("!skeleton")
class DichiarazioniOptJpa implements DichiarazioniTracciato {

    private final EntityManager entita;
    private final ConteggioOptRepository conteggi;

    DichiarazioniOptJpa(EntityManager entita, ConteggioOptRepository conteggi) {
        this.entita = entita;
        this.conteggi = conteggi;
    }

    @Override
    public TracciatoMonitoraggio tracciato() {
        return TracciatoMonitoraggio.TM_OPT_01;
    }

    @Override
    public List<Trimestre> periodiRendicontati() {
        return entita.createQuery("""
                select distinct r.anno as anno, r.trimestre as trimestre
                from ConteggioOptJpa r order by r.anno, r.trimestre
                """, Tuple.class).getResultList().stream()
                .map(RighePeriodo::periodo)
                .toList();
    }

    @Override
    public List<String> codiciDichiarati(Trimestre trimestre) {
        return conteggi.cercaCodiciDichiarati(trimestre.anno(), trimestre.numero());
    }
}
