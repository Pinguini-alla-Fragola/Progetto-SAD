package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.DichiarazioniTracciato;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Schede trimestrali degli operatori (TM-OP-01) già inviate. */
@Repository
@Profile("!skeleton")
class DichiarazioniSchedeJpa implements DichiarazioniTracciato {

    private final EntityManager entita;

    DichiarazioniSchedeJpa(EntityManager entita) {
        this.entita = entita;
    }

    @Override
    public TracciatoMonitoraggio tracciato() {
        return TracciatoMonitoraggio.TM_OP_01;
    }

    @Override
    public List<Trimestre> periodiRendicontati() {
        return entita.createQuery("""
                select distinct r.anno as anno, r.trimestre as trimestre
                from SchedaOperatoreJpa r order by r.anno, r.trimestre
                """, Tuple.class).getResultList().stream()
                .map(RighePeriodo::periodo)
                .toList();
    }

    @Override
    public List<String> codiciDichiarati(Trimestre trimestre) {
        return entita.createQuery("""
                select distinct key(c) from SchedaOperatoreJpa s join s.conteggi c
                where s.anno = :anno and s.trimestre = :trimestre
                order by key(c)
                """, String.class)
                .setParameter("anno", trimestre.anno())
                .setParameter("trimestre", trimestre.numero())
                .getResultList();
    }
}
