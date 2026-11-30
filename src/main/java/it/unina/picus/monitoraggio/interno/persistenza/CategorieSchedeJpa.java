package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.CategorieSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.CategorieConteggiRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorieImmutabileException;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreGiaPubblicataException;
import org.springframework.jdbc.core.simple.JdbcClient;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.NoSuchElementException;
import java.util.Optional;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Persiste le versioni delle categorie e le associazioni per trimestre.
 */
@Repository
@Profile("!skeleton")
public class CategorieSchedeJpa implements CategorieSchedeRendicontabili, CategorieConteggiRendicontabili, ArchivioVersioniCategorie {

    private final EntityManager entita;
    private final JdbcClient jdbc;

    /**
     * Collega l'adattatore al contesto di persistenza condiviso.
     *
     * @param entita gestore JPA
     */
    public CategorieSchedeJpa(EntityManager entita, JdbcClient jdbc) {
        this.entita = entita;
        this.jdbc = jdbc;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public ConfigurazioneTrimestre configurazionePer(Trimestre trimestre) {
        return configurazionePer(TracciatoMonitoraggio.TM_OP_01, trimestre);
    }

    @Override
    @Transactional(readOnly = true)
    public ConfigurazioneTrimestre perConteggiOpt(Trimestre trimestre) {
        return configurazionePer(TracciatoMonitoraggio.TM_OPT_01, trimestre);
    }

    private ConfigurazioneTrimestre configurazionePer(TracciatoMonitoraggio tipo, Trimestre trimestre) {
        String tracciato = tipo.codice();
        List<ConfigurazioneTrimestreJpa> righe = entita.createQuery("""
                select c from ConfigurazioneTrimestreJpa c
                join fetch c.versione v
                left join fetch v.voci
                where c.id.tracciato = :tracciato
                  and c.id.anno = :anno
                  and c.id.trimestre = :trimestre
                """, ConfigurazioneTrimestreJpa.class)
                .setParameter("tracciato", tracciato)
                .setParameter("anno", trimestre.anno())
                .setParameter("trimestre", trimestre.numero())
                .getResultList();
        if (righe.isEmpty()) {
            boolean esistonoPubblicazioni = !entita.createQuery("""
                    select v.id from VersioneCategorieJpa v
                    where v.tracciato = :tracciato and v.stato = :pubblicata
                    """, UUID.class)
                    .setParameter("tracciato", tracciato)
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

    @Override
    public void creaBozza(VersioneCategorie versione) {
        jdbc.sql("""
                insert into monitoraggio_versioni_categorie
                    (id, tracciato, codice_versione, stato, descrizione, creata_il)
                values (:id, :tracciato, :codice, 'BOZZA', :descrizione, :creata)
                """).param("id", versione.id()).param("tracciato", versione.tracciato().codice())
                .param("codice", versione.codiceVersione()).param("descrizione", versione.descrizione())
                .param("creata", versione.creataIl().atOffset(ZoneOffset.UTC)).update();
        scriviVoci(versione);
    }

    @Override
    public void aggiornaBozza(VersioneCategorie versione, long revisioneAttesa) {
        if (!"BOZZA".equals(bloccaVersione(versione.tracciato(), versione.id()))) {
            throw new VersioneCategorieImmutabileException();
        }
        int aggiornate = jdbc.sql("""
                update monitoraggio_versioni_categorie
                set descrizione = :descrizione, versione_record = versione_record + 1
                where id = :id and stato = 'BOZZA' and versione_record = :revisione
                """).param("id", versione.id()).param("descrizione", versione.descrizione())
                .param("revisione", revisioneAttesa).update();
        if (aggiornate == 0) {
            throw new IllegalStateException("La bozza è stata modificata. Ricarica la versione prima di aggiornare.");
        }
        jdbc.sql("delete from monitoraggio_voci_versione_categorie where versione_id = :id")
                .param("id", versione.id()).update();
        scriviVoci(versione);
        entita.clear();
    }

    @Override
    public void pubblicaPerTrimestre(TracciatoMonitoraggio tracciato, UUID id, Trimestre trimestre, Instant istante) {
        String stato = bloccaVersione(tracciato, id);
        if ("LEGACY".equals(stato)) {
            throw new VersioneCategorieImmutabileException();
        }
        var data = istante.atOffset(ZoneOffset.UTC);
        int assegnate = jdbc.sql("""
                insert into monitoraggio_configurazioni_trimestre
                    (tracciato, anno, trimestre, versione_id, assegnata_il)
                values (:tracciato, :anno, :trimestre, :versione, :data)
                on conflict (tracciato, anno, trimestre) do nothing
                """).param("tracciato", tracciato.codice()).param("anno", trimestre.anno())
                .param("trimestre", trimestre.numero()).param("versione", id).param("data", data).update();
        if (assegnate == 0) {
            throw new ConfigurazioneTrimestreGiaPubblicataException();
        }
        if ("BOZZA".equals(stato)) {
            jdbc.sql("""
                    update monitoraggio_versioni_categorie
                    set stato = 'PUBBLICATA', pubblicata_il = :data, versione_record = versione_record + 1
                    where id = :id and stato = 'BOZZA'
                    """).param("id", id).param("data", data).update();
        }
        if (tracciato == TracciatoMonitoraggio.TM_OPT_01) {
            jdbc.sql("""
                    insert into monitoraggio_categorie (codice, descrizione, attiva)
                    select codice, descrizione, false from monitoraggio_voci_versione_categorie
                    where versione_id = :id order by codice
                    on conflict (codice) do nothing
                    """).param("id", id).update();
        }
    }

    @Override
    public List<Edizione> elencaVersioni(TracciatoMonitoraggio tracciato) {
        return entita.createQuery("""
                select v from VersioneCategorieJpa v left join fetch v.voci
                where v.tracciato = :tracciato order by v.creataIl desc, v.id
                """, VersioneCategorieJpa.class).setParameter("tracciato", tracciato.codice()).getResultList()
                .stream().map(this::edizione).toList();
    }

    @Override
    public Optional<Edizione> trovaVersione(TracciatoMonitoraggio tracciato, UUID id) {
        return Optional.ofNullable(entita.find(VersioneCategorieJpa.class, id))
                .filter(v -> v.aDominio().tracciato() == tracciato).map(this::edizione);
    }

    private String bloccaVersione(TracciatoMonitoraggio tracciato, UUID id) {
        return jdbc.sql("""
                select stato from monitoraggio_versioni_categorie
                where id = :id and tracciato = :tracciato for update
                """).param("id", id).param("tracciato", tracciato.codice()).query(String.class).optional()
                .orElseThrow(() -> new NoSuchElementException("Versione di categorie non trovata"));
    }

    private void scriviVoci(VersioneCategorie versione) {
        for (var voce : versione.voci()) {
            jdbc.sql("""
                    insert into monitoraggio_voci_versione_categorie
                        (versione_id, codice, descrizione, definizione, ordine)
                    values (:id, :codice, :descrizione, :definizione, :ordine)
                    """).param("id", versione.id()).param("codice", voce.codice())
                    .param("descrizione", voce.descrizione()).param("definizione", voce.definizione())
                    .param("ordine", voce.ordine()).update();
        }
    }

    private Edizione edizione(VersioneCategorieJpa entitaVersione) {
        var versione = entitaVersione.aDominio();
        var trimestri = jdbc.sql("""
                select anno, trimestre from monitoraggio_configurazioni_trimestre
                where versione_id = :id order by anno, trimestre
                """).param("id", versione.id()).query((rs, riga) -> new Trimestre(rs.getInt(1), rs.getInt(2))).list();
        return new Edizione(versione, entitaVersione.revisione(), trimestri);
    }
}
