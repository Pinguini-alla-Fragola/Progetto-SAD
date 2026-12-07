package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaSintesi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VersioneScheda;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeOperatore;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeOperatore.SchedaBloccata;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchedeRendicontabili;
import it.unina.picus.monitoraggio.interno.dominio.RicercaSchede;
import it.unina.picus.monitoraggio.interno.dominio.RicercaSchede.ParolaScheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.QueryHql;
import it.unina.picus.shared.RicercaTestuale;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Adattatore JPA delle schede personali. Il vincolo sul periodo arbitra gli invii concorrenti. */
@Repository
public class ArchivioSchedeJpa implements ArchivioSchedeOperatore, ArchivioSchedeRendicontabili {

    private static final String VINCOLO_PRIMO_INVIO = "uq_scheda_operatore_periodo";
    private static final String PROIEZIONE_SINTESI = """
            select s.id, s.operatoreId, s.anno, s.trimestre, s.inviataIl from SchedaOperatoreJpa s
            """;
    private static final String PER_PERIODO = " where s.anno = :anno and s.trimestre = :trimestre";
    private static final String ORDINE_INVIO = " order by s.inviataIl, s.id";
    /** Periodo come lo scrive la pagina, per cercarlo con le stesse parole. */
    private static final String PERIODO =
            "concat(cast(s.anno as String), ' · ', cast(s.trimestre as String), 'º trimestre')";

    private final EntityManager entita;

    /**
     * Collega l'archivio al contesto di persistenza della transazione corrente.
     *
     * @param entita gestore JPA condiviso
     */
    public ArchivioSchedeJpa(EntityManager entita) {
        this.entita = entita;
    }

    /** {@inheritDoc} */
    @Override
    public void registra(SchedaOperatore scheda, UUID versioneCategorieId) {
        entita.persist(new SchedaOperatoreJpa(scheda, versioneCategorieId));
        try {
            entita.flush();
        } catch (ConstraintViolationException ex) {
            if (vincoloPrimoInvio(ex.getConstraintName())) {
                throw new SchedaGiaInviataException();
            }
            throw ex;
        }
    }

    /** {@inheritDoc} */
    @Override
    public void bloccaTrimestre(Trimestre trimestre) {
        // Chiave derivata dal periodo: una collisione fa solo attendere l'invio di un altro trimestre.
        long chiave = UUID.nameUUIDFromBytes(("monitoraggio.schede:" + trimestre.anno() + ":" + trimestre.numero())
                .getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        entita.createNativeQuery("select 1 from pg_advisory_xact_lock(:chiave)", Integer.class)
                .setParameter("chiave", chiave)
                .getSingleResult();
    }

    /** {@inheritDoc} */
    @Override
    public Set<UUID> operatoriConScheda(Trimestre trimestre) {
        return Set.copyOf(entita.createQuery("select s.operatoreId from SchedaOperatoreJpa s" + PER_PERIODO, UUID.class)
                .setParameter("anno", trimestre.anno())
                .setParameter("trimestre", trimestre.numero())
                .getResultList());
    }

    /** {@inheritDoc} */
    @Override
    public Optional<SchedaBloccata> bloccaPerRettifica(UUID id) {
        return Optional.ofNullable(entita.find(SchedaOperatoreJpa.class, id, LockModeType.PESSIMISTIC_WRITE))
                .map(SchedaOperatoreJpa::aSchedaBloccata);
    }

    /** {@inheritDoc} */
    @Override
    public VersioneScheda rettifica(UUID id, DatiSchedaOperatore dati, UUID versioneCategorieId, Instant istante) {
        SchedaOperatoreJpa scheda = Optional.ofNullable(entita.find(SchedaOperatoreJpa.class, id))
                .orElseThrow(() -> new IllegalStateException("Scheda da rettificare non bloccata"));
        VersioneScheda versione = scheda.rettifica(dati, versioneCategorieId, istante);
        entita.flush();
        return versione;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<SchedaOperatore> cerca(UUID id, Consumer<UUID> verificaTitolare) {
        return Optional.ofNullable(entita.find(SchedaOperatoreJpa.class, id)).map(scheda -> {
            verificaTitolare.accept(scheda.operatoreId());
            return scheda.aScheda();
        });
    }

    /** {@inheritDoc} */
    @Override
    public List<SchedaSintesi> perOperatore(UUID operatoreId) {
        return entita.createQuery(PROIEZIONE_SINTESI + " where s.operatoreId = :id" + ORDINE_INVIO, RigaSintesi.class)
                .setParameter("id", operatoreId)
                .getResultList().stream().map(RigaSintesi::aSintesi).toList();
    }

    /** {@inheritDoc} */
    @Override
    public List<SchedaSintesi> perOperatore(UUID operatoreId, RicercaSchede ricerca, Paginazione pagina) {
        return leggi(Condizioni.perOperatore(operatoreId, ricerca), " order by s.inviataIl desc, s.id desc", pagina);
    }

    /** {@inheritDoc} */
    @Override
    public long contaPerOperatore(UUID operatoreId, RicercaSchede ricerca) {
        return conta(Condizioni.perOperatore(operatoreId, ricerca));
    }

    /** {@inheritDoc} */
    @Override
    public List<Integer> anniPerOperatore(UUID operatoreId) {
        return entita.createQuery("select distinct s.anno from SchedaOperatoreJpa s where s.operatoreId = :id"
                        + " order by s.anno desc", Integer.class)
                .setParameter("id", operatoreId)
                .getResultList();
    }

    /** {@inheritDoc} */
    @Override
    public List<SchedaSintesi> perTrimestre(Trimestre trimestre, RicercaSchede ricerca, Paginazione pagina) {
        return leggi(Condizioni.perTrimestre(trimestre, ricerca), ORDINE_INVIO, pagina);
    }

    /** {@inheritDoc} */
    @Override
    public long contaPerTrimestre(Trimestre trimestre, RicercaSchede ricerca) {
        return conta(Condizioni.perTrimestre(trimestre, ricerca));
    }

    private List<SchedaSintesi> leggi(Condizioni condizioni, String ordine, Paginazione pagina) {
        return condizioni.parametri(entita.createQuery(
                        QueryHql.componi(PROIEZIONE_SINTESI, " where ", condizioni.clausola(), ordine),
                        RigaSintesi.class))
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList().stream().map(RigaSintesi::aSintesi).toList();
    }

    private long conta(Condizioni condizioni) {
        return condizioni.parametri(entita.createQuery(
                QueryHql.componi("select count(s) from SchedaOperatoreJpa s where ", condizioni.clausola()),
                Long.class))
                .getSingleResult();
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<VersioneInviata> elencaVersioniInviate(Trimestre trimestre) {
        return entita.createQuery("select s from SchedaOperatoreJpa s left join fetch s.conteggi"
                        + PER_PERIODO + ORDINE_INVIO, SchedaOperatoreJpa.class)
                .setParameter("anno", trimestre.anno())
                .setParameter("trimestre", trimestre.numero())
                .getResultList().stream().map(SchedaOperatoreJpa::aVersioneInviata).toList();
    }

    /** PostgreSQL restituisce il vincolo, H2 può indicare l'indice generato per quel vincolo. */
    private static boolean vincoloPrimoInvio(String nome) {
        if (nome == null) {
            return false;
        }
        String normalizzato = nome.toLowerCase(Locale.ROOT);
        return normalizzato.equals(VINCOLO_PRIMO_INVIO)
                || normalizzato.startsWith("public." + VINCOLO_PRIMO_INVIO + "_index_");
    }

    /**
     * Condizioni di un elenco di schede: il perimetro (titolare o periodo) più anno e parole cercate. Ogni parola
     * deve comparire nell'identificativo o nel periodo della scheda («2025 · 1º trimestre», come nella pagina) oppure,
     * nell'elenco del Banco, nel nome o nell'identificativo del titolare.
     */
    private static final class Condizioni {
        private final StringBuilder clausola;
        private final Map<String, Object> valori = new HashMap<>();

        private Condizioni(String perimetro, Map<String, Object> parametri, RicercaSchede ricerca) {
            clausola = new StringBuilder(perimetro);
            valori.putAll(parametri);
            if (ricerca.anno() != null) {
                clausola.append(" and s.anno = :annoCercato");
                valori.put("annoCercato", ricerca.anno());
            }
            for (int indice = 0; indice < ricerca.parole().size(); indice++) {
                ParolaScheda parola = ricerca.parole().get(indice);
                String modello = "modello" + indice;
                List<String> alternative = new ArrayList<>(List.of(
                        RicercaTestuale.contiene("cast(s.id as String)", modello),
                        RicercaTestuale.contiene(PERIODO, modello)));
                valori.put(modello, RicercaTestuale.modello(parola.parola()));
                if (parola.operatori() != null) {
                    alternative.add(RicercaTestuale.contiene("cast(s.operatoreId as String)", modello));
                    if (!parola.operatori().isEmpty()) {
                        alternative.add("s.operatoreId in :operatori" + indice);
                        valori.put("operatori" + indice, parola.operatori());
                    }
                }
                clausola.append(" and (").append(String.join(" or ", alternative)).append(')');
            }
        }

        static Condizioni perOperatore(UUID operatoreId, RicercaSchede ricerca) {
            return new Condizioni("s.operatoreId = :id", Map.of("id", operatoreId), ricerca);
        }

        static Condizioni perTrimestre(Trimestre trimestre, RicercaSchede ricerca) {
            return new Condizioni("s.anno = :anno and s.trimestre = :trimestre",
                    Map.of("anno", trimestre.anno(), "trimestre", trimestre.numero()), ricerca);
        }

        String clausola() {
            return clausola.toString();
        }

        <T> TypedQuery<T> parametri(TypedQuery<T> query) {
            valori.forEach(query::setParameter);
            return query;
        }
    }

    /** Proiezione delle sole colonne di sintesi, senza anagrafica e conteggi. */
    public record RigaSintesi(UUID id, UUID operatoreId, int anno, int trimestre, Instant inviataIl) {
        SchedaSintesi aSintesi() {
            return new SchedaSintesi(id, operatoreId, new Trimestre(anno, trimestre), inviataIl);
        }
    }
}
