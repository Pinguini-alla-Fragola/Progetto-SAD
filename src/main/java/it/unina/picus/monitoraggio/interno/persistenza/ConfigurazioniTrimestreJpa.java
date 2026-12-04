package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.CategorieOptRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.CategorieSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VersioniProvvisorie;
import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Configurazione delle categorie applicabile a un trimestre, per le schede (TM-OP-01) e i conteggi (TM-OPT-01). */
@Repository
@Profile("!skeleton")
class ConfigurazioniTrimestreJpa
        implements CategorieSchedeRendicontabili, CategorieOptRendicontabili, VersioniProvvisorie {

    private static final String CODICE_VERSIONE_PROVVISORIA = "v0.1";

    private final EntityManager entita;
    private final ConfigurazioneMonitoraggioRepository configurazioni;

    ConfigurazioniTrimestreJpa(EntityManager entita, ConfigurazioneMonitoraggioRepository configurazioni) {
        this.entita = entita;
        this.configurazioni = configurazioni;
    }

    @Override
    @Transactional(readOnly = true)
    public ConfigurazioneTrimestre configurazioneOptPer(Trimestre trimestre) {
        return configurazionePer(TracciatoMonitoraggio.TM_OPT_01, trimestre);
    }

    @Override
    @Transactional
    public ConfigurazioneTrimestre configurazionePerInvio(Trimestre trimestre) {
        configurazioni.bloccaPerRegistrazione()
                .orElseThrow(() -> new IllegalStateException("Configurazione del monitoraggio assente."));
        return configurazionePer(trimestre);
    }

    @Override
    @Transactional(readOnly = true)
    public ConfigurazioneTrimestre configurazionePer(Trimestre trimestre) {
        return configurazionePer(TracciatoMonitoraggio.TM_OP_01, trimestre);
    }

    @Override
    @Transactional(readOnly = true)
    public VersioneCategorie versioneProvvisoria(TracciatoMonitoraggio tracciato) {
        return entita.createQuery("""
                select distinct v from VersioneCategorieJpa v
                left join fetch v.voci
                where v.tracciato = :tracciato and v.stato = :legacy and v.codiceVersione = :codice
                """, VersioneCategorieJpa.class)
            .setParameter("tracciato", tracciato.codice())
            .setParameter("legacy", StatoVersioneCategorie.LEGACY)
            .setParameter("codice", CODICE_VERSIONE_PROVVISORIA)
            .getResultStream()
            .findFirst()
            .map(VersioneCategorieJpa::aDominio)
            .orElseThrow(() -> new IllegalStateException(
                    "Versione provvisoria " + CODICE_VERSIONE_PROVVISORIA + " assente per " + tracciato.codice()));
    }

    private ConfigurazioneTrimestre configurazionePer(TracciatoMonitoraggio tracciato, Trimestre trimestre) {
        String codiceTracciato = tracciato.codice();
        List<ConfigurazioneTrimestreJpa> righe = entita.createQuery("""
                select c from ConfigurazioneTrimestreJpa c
                join fetch c.versione v
                left join fetch v.voci
                where c.id.tracciato = :tracciato
                  and c.id.anno = :anno
                  and c.id.trimestre = :trimestre
                """, ConfigurazioneTrimestreJpa.class)
            .setParameter("tracciato", codiceTracciato)
            .setParameter("anno", trimestre.anno())
            .setParameter("trimestre", trimestre.numero())
            .getResultList();
        if (righe.isEmpty()) {
            boolean esistonoPubblicazioni = !entita.createQuery("""
                    select v.id from VersioneCategorieJpa v
                    where v.tracciato = :tracciato and v.stato = :pubblicata
                    """, UUID.class)
                .setParameter("tracciato", codiceTracciato)
                .setParameter("pubblicata", StatoVersioneCategorie.PUBBLICATA)
                .setMaxResults(1)
                .getResultList()
                .isEmpty();
            return new ConfigurazioneTrimestre.NonConfigurata(trimestre, !esistonoPubblicazioni);
        }
        ConfigurazioneTrimestreJpa riga = righe.getFirst();
        VersioneCategorie versione = riga.versione().aDominio();
        if (versione.stato() == StatoVersioneCategorie.LEGACY) {
            return new ConfigurazioneTrimestre.LegacyProvvisoria(trimestre, versione, riga.assegnataIl());
        }
        return new ConfigurazioneTrimestre.Pubblicata(trimestre, versione, riga.assegnataIl());
    }
}
