package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreGiaPubblicataException;
import it.unina.picus.monitoraggio.interno.dominio.ConfigurazioneTrimestreIncompatibileException;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DichiarazioniTracciato;
import it.unina.picus.monitoraggio.interno.dominio.RisorsaMonitoraggioNonTrovataException;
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
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Adattatore JPA per il ciclo bozze/pubblicazione delle categorie dei tracciati di monitoraggio (#246, #172, #41).
 * Le dichiarazioni già registrate si leggono dalla {@link DichiarazioniTracciato} di ciascun tracciato.
 */
@Repository
@Profile("!skeleton")
class ArchivioVersioniCategorieJpa implements ArchivioVersioniCategorie {

    private final EntityManager entita;
    private final ConfigurazioneMonitoraggioRepository configurazioni;
    private final Map<TracciatoMonitoraggio, DichiarazioniTracciato> perTracciato =
            new EnumMap<>(TracciatoMonitoraggio.class);

    ArchivioVersioniCategorieJpa(EntityManager entita, ConfigurazioneMonitoraggioRepository configurazioni,
            List<DichiarazioniTracciato> dichiarazioni) {
        this.entita = entita;
        this.configurazioni = configurazioni;
        dichiarazioni.forEach(d -> perTracciato.put(d.tracciato(), d));
        for (TracciatoMonitoraggio tracciato : TracciatoMonitoraggio.values()) {
            if (!perTracciato.containsKey(tracciato)) {
                throw new IllegalStateException("Dichiarazioni non disponibili per il tracciato " + tracciato.codice());
            }
        }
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
                .map(riga -> new Assegnazione(RighePeriodo.periodo(riga), riga.get("versioneId", UUID.class),
                        riga.get("codiceVersione", String.class), riga.get("descrizione", String.class),
                        riga.get("stato", StatoVersioneCategorie.class)))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Trimestre> elencaPeriodiRendicontati(TracciatoMonitoraggio tracciato) {
        return dichiarazioni(tracciato).periodiRendicontati();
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
        VersioneCategorieJpa bozza = VersioneCategorieJpa.nuovaBozza(
            UUID.randomUUID(), tracciato, codiceVersione, descrizione, adesso, voci);
        try {
            entita.persist(bozza);
            entita.flush();
        } catch (PersistenceException ex) {
            if (violaUnicita(ex)) {
                throw new ConflittoMonitoraggioException("Esiste già una versione con codice " + codiceVersione.trim()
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
            throw new ConflittoMonitoraggioException("La versione è cambiata. Riapri la bozza prima di salvarla.");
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
        long versioneAttesa,
        Instant adesso) {
        Objects.requireNonNull(trimestre, "trimestre");
        // Coordinamento con gli invii di entrambi i tracciati: la pubblicazione attende quelli in corso
        // e ne vede le voci; la prima pubblicazione cambia inoltre il regime degli altri trimestri.
        configurazioni.bloccaInScrittura()
                .orElseThrow(ConfigurazioneMonitoraggioRepository::assente);
        VersioneCategorieJpa versione = caricaVersionePerTracciatoConLock(tracciato, versioneId);
        if (versione.versioneRecord() != versioneAttesa) {
            throw new ConflittoMonitoraggioException("La versione è cambiata. Controllala di nuovo prima di pubblicarla.");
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
        var codiciDichiarati = dichiarazioni(tracciato).codiciDichiarati(trimestre);
        if (codiciDichiarati.isEmpty()) {
            return;
        }
        var ammessi = versione.aDominio().codiciAmmessi();
        var mancanti = codiciDichiarati.stream().filter(codice -> !ammessi.contains(codice)).toList();
        if (!mancanti.isEmpty()) {
            throw new ConfigurazioneTrimestreIncompatibileException(mancanti);
        }
    }

    private DichiarazioniTracciato dichiarazioni(TracciatoMonitoraggio tracciato) {
        return perTracciato.get(tracciato);
    }

    private VersioneCategorieJpa caricaVersionePerTracciatoConLock(TracciatoMonitoraggio tracciato, UUID versioneId) {
        VersioneCategorieJpa trovata = entita.find(VersioneCategorieJpa.class, versioneId, LockModeType.PESSIMISTIC_WRITE);
        if (trovata == null || !tracciato.codice().equals(trovata.tracciato())) {
            throw new RisorsaMonitoraggioNonTrovataException("Versione categorie non trovata per il tracciato " + tracciato.codice() + ".");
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
