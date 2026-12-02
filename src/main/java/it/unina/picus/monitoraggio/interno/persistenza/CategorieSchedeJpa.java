package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie;
import it.unina.picus.monitoraggio.interno.dominio.CategorieOptRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.CategorieSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreGiaPubblicataException;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreIncompatibileException;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorieImmutabileException;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.Tuple;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Adattatore JPA per il ciclo bozze/pubblicazione e la risoluzione per trimestre
 * delle categorie dei tracciati di monitoraggio (#246, #172, #41).
 */
@Repository
@Profile("!skeleton")
public class CategorieSchedeJpa implements CategorieSchedeRendicontabili,
        CategorieOptRendicontabili, ArchivioVersioniCategorie {

    private final EntityManager entita;
    private final ConfigurazioneMonitoraggioRepository configurazioni;
    private final ConteggioOptRepository conteggi;

    public CategorieSchedeJpa(EntityManager entita, ConfigurazioneMonitoraggioRepository configurazioni,
            ConteggioOptRepository conteggi) {
        this.entita = entita;
        this.configurazioni = configurazioni;
        this.conteggi = conteggi;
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

    @Override
    @Transactional(readOnly = true)
    public List<Assegnazione> elencaAssegnazioni(TracciatoMonitoraggio tracciato) {
        return entita.createQuery("""
                select c.id.anno as anno, c.id.trimestre as trimestre, v.id as versioneId,
                       v.codiceVersione as codiceVersione, v.descrizione as descrizione, v.stato as stato
                from ConfigurazioneTrimestreJpa c join c.versione v
                where c.id.tracciato = :tracciato
                order by c.id.anno, c.id.trimestre
                """, Tuple.class)
                .setParameter("tracciato", tracciato.codice())
                .getResultList().stream()
                .map(riga -> new Assegnazione(periodo(riga), riga.get("versioneId", UUID.class),
                        riga.get("codiceVersione", String.class), riga.get("descrizione", String.class),
                        riga.get("stato", StatoVersioneCategorie.class)))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Trimestre> elencaPeriodiRendicontati(TracciatoMonitoraggio tracciato) {
        // Due query fisse, una per tracciato: nessun testo JPQL composto a runtime.
        String jpql = switch (tracciato) {
            case TM_OPT_01 -> """
                    select distinct r.anno as anno, r.trimestre as trimestre
                    from ConteggioOptJpa r order by r.anno, r.trimestre
                    """;
            case TM_OP_01 -> """
                    select distinct r.anno as anno, r.trimestre as trimestre
                    from SchedaOperatoreJpa r order by r.anno, r.trimestre
                    """;
        };
        return entita.createQuery(jpql, Tuple.class).getResultList().stream()
                .map(CategorieSchedeJpa::periodo)
                .toList();
    }

    private static Trimestre periodo(Tuple riga) {
        return new Trimestre(riga.get("anno", Integer.class), riga.get("trimestre", Integer.class));
    }

    @Override
    @Transactional(readOnly = true)
    public List<VersioneCategorie> elencaVersioni(TracciatoMonitoraggio tracciato) {
        return entita.createQuery("""
                select distinct v from VersioneCategorieJpa v
                left join fetch v.voci
                where v.tracciato = :tracciato
                order by v.creataIl desc, v.codiceVersione asc
                """, VersioneCategorieJpa.class)
            .setParameter("tracciato", tracciato.codice())
            .getResultList()
            .stream()
            .map(VersioneCategorieJpa::aDominio)
            .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<VersioneCategorie> trovaVersione(TracciatoMonitoraggio tracciato, UUID versioneId) {
        return Optional.ofNullable(entita.find(VersioneCategorieJpa.class, versioneId))
                .filter(versione -> tracciato.codice().equals(versione.tracciato()))
                .map(VersioneCategorieJpa::aDominio);
    }

    @Override
    @Transactional
    public VersioneCategorie creaBozza(
        TracciatoMonitoraggio tracciato,
        String codiceVersione,
        String descrizione,
        Instant adesso,
        List<VoceCategoriaVersione> voci) {
        Long duplicati = entita.createQuery("""
                select count(v) from VersioneCategorieJpa v
                where v.tracciato = :tracciato and v.codiceVersione = :codice
                """, Long.class)
            .setParameter("tracciato", tracciato.codice())
            .setParameter("codice", codiceVersione.trim())
            .getSingleResult();
        if (duplicati != null && duplicati > 0) {
            throw new IllegalStateException("Esiste già una versione con codice " + codiceVersione.trim()
                + " per il tracciato " + tracciato.codice() + ".");
        }
        VersioneCategorieJpa bozza = VersioneCategorieJpa.nuovaBozza(
            UUID.randomUUID(), tracciato, codiceVersione, descrizione, adesso, voci);
        try {
            entita.persist(bozza);
            entita.flush();
        } catch (PersistenceException ex) {
            if (violaUnicita(ex)) {
                throw new IllegalStateException("Esiste già una versione con codice " + codiceVersione.trim()
                    + " per il tracciato " + tracciato.codice() + ".", ex);
            }
            throw ex;
        }
        return bozza.aDominio();
    }

    @Override
    @Transactional
    public VersioneCategorie aggiornaBozza(
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        long versioneAttesa,
        String descrizione,
        List<VoceCategoriaVersione> voci) {
        VersioneCategorieJpa bozza = caricaVersionePerTracciatoConLock(tracciato, versioneId);
        if (bozza.versioneRecord() != versioneAttesa) {
            throw new IllegalStateException("La versione è cambiata. Riapri la bozza prima di salvarla.");
        }
        bozza.aggiornaBozza(descrizione, voci);
        entita.flush();
        // Le modifiche alle sole voci possono lasciare invariata la revisione della loro versione.
        if (bozza.versioneRecord() == versioneAttesa) {
            entita.lock(bozza, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        }
        return bozza.aDominio();
    }

    @Override
    @Transactional
    public VersioneCategorie pubblicaPerTrimestre(
        TracciatoMonitoraggio tracciato,
        UUID versioneId,
        Trimestre trimestre,
        Long versioneAttesa,
        Instant adesso) {
        Objects.requireNonNull(trimestre, "trimestre");
        // Coordinamento con gli invii di entrambi i tracciati: la pubblicazione attende quelli in corso
        // e ne vede le voci; la prima pubblicazione cambia inoltre il regime degli altri trimestri.
        configurazioni.bloccaPerPubblicazione()
                .orElseThrow(() -> new IllegalStateException("Configurazione del monitoraggio assente."));
        VersioneCategorieJpa versione = caricaVersionePerTracciatoConLock(tracciato, versioneId);
        if (versioneAttesa != null && versione.versioneRecord() != versioneAttesa) {
            throw new IllegalStateException("La versione è cambiata. Controllala di nuovo prima di pubblicarla.");
        }
        ConfigurazioneTrimestreJpa.Id idTrimestre =
            new ConfigurazioneTrimestreJpa.Id(tracciato.codice(), trimestre.anno(), trimestre.numero());
        if (entita.find(ConfigurazioneTrimestreJpa.class, idTrimestre, LockModeType.PESSIMISTIC_WRITE) != null) {
            throw new ConfigurazioneTrimestreGiaPubblicataException(
                "Il trimestre " + trimestre.anno() + "-T" + trimestre.numero()
                    + " ha già una configurazione pubblicata per " + tracciato.codice() + ".");
        }
        if (versione.stato() == StatoVersioneCategorie.LEGACY) {
            throw new VersioneCategorieImmutabileException("Una versione LEGACY non può essere pubblicata su un trimestre.");
        }
        verificaCoperturaConteggi(tracciato, trimestre, versione);
        if (versione.stato() == StatoVersioneCategorie.BOZZA) {
            versione.pubblica(adesso);
        }
        try {
            entita.persist(ConfigurazioneTrimestreJpa.assegna(tracciato, trimestre, versione, adesso));
            entita.flush();
        } catch (PersistenceException ex) {
            if (violaUnicita(ex)) {
                throw new ConfigurazioneTrimestreGiaPubblicataException(
                    "Il trimestre " + trimestre.anno() + "-T" + trimestre.numero()
                        + " ha già una configurazione pubblicata per " + tracciato.codice() + ".",
                    ex);
            }
            throw ex;
        }
        return versione.aDominio();
    }

    /** Verifica che la pubblicazione lasci valida ogni voce già dichiarata per il trimestre. */
    private void verificaCoperturaConteggi(
            TracciatoMonitoraggio tracciato, Trimestre trimestre, VersioneCategorieJpa versione) {
        var codiciDichiarati = switch (tracciato) {
            case TM_OPT_01 -> conteggi.cercaCodiciDichiarati(trimestre.anno(), trimestre.numero());
            case TM_OP_01 -> entita.createQuery("""
                    select distinct key(c) from SchedaOperatoreJpa s join s.conteggi c
                    where s.anno = :anno and s.trimestre = :trimestre
                    order by key(c)
                    """, String.class)
                    .setParameter("anno", trimestre.anno())
                    .setParameter("trimestre", trimestre.numero())
                    .getResultList();
        };
        if (codiciDichiarati.isEmpty()) return;

        var ammessi = versione.aDominio().codiciAmmessi();
        var mancanti = codiciDichiarati.stream().filter(codice -> !ammessi.contains(codice)).toList();
        if (!mancanti.isEmpty()) {
            throw new ConfigurazioneTrimestreIncompatibileException(mancanti);
        }
    }

    private VersioneCategorieJpa caricaVersionePerTracciatoConLock(TracciatoMonitoraggio tracciato, UUID versioneId) {
        VersioneCategorieJpa trovata = entita.find(VersioneCategorieJpa.class, versioneId, LockModeType.PESSIMISTIC_WRITE);
        if (trovata == null || !tracciato.codice().equals(trovata.tracciato())) {
            throw new NoSuchElementException("Versione categorie non trovata per il tracciato " + tracciato.codice() + ".");
        }
        return trovata;
    }

    private static boolean violaUnicita(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException violazione && "23505".equals(violazione.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
