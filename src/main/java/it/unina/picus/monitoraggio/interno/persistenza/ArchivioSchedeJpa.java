package it.unina.picus.monitoraggio.interno.persistenza;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Selection;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Repository;

import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchede;
import it.unina.picus.monitoraggio.interno.dominio.DatiScheda;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException;
import it.unina.picus.monitoraggio.interno.dominio.SchedaInElenco;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaOperatore;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.OreTipologia;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.VersioneScheda;
import it.unina.picus.monitoraggio.interno.dominio.Voce;
import it.unina.picus.shared.MappaCompleta;
import it.unina.picus.shared.Paginazione;

/** Adattatore JPA dell'archivio delle schede. Il vincolo unico su autore e trimestre arbitra gli invii concorrenti. */
@Repository
class ArchivioSchedeJpa implements ArchivioSchede {

    private static final String VINCOLO_TRIMESTRE = "uq_monitoraggio_schede_trimestre";
    private static final String DEL_TRIMESTRE = " where s.anno = :anno and s.trimestre = :trimestre";
    private static final String DELL_AUTORE = " where s.autoreId = :autore";

    private static final String NELL_ANNO = " and s.anno = :anno";
    private static final String PIU_RECENTI_PRIMA = " order by s.anno desc, s.trimestre desc";
    private static final String ELENCO_DELL_AUTORE = "select s from SchedaJpa s" + DELL_AUTORE + PIU_RECENTI_PRIMA;
    private static final String ELENCO_DELL_AUTORE_NELL_ANNO = "select s from SchedaJpa s" + DELL_AUTORE + NELL_ANNO
            + PIU_RECENTI_PRIMA;
    private static final String CONTEGGIO_DELL_AUTORE = "select count(s) from SchedaJpa s" + DELL_AUTORE;
    private static final String CONTEGGIO_DELL_AUTORE_NELL_ANNO = CONTEGGIO_DELL_AUTORE + NELL_ANNO;

    /** Attributo di {@link SchedaJpa} di ogni voce: manca una voce e la classe non si carica. */
    private static final Map<Voce, String> ATTRIBUTI = MappaCompleta.di(Voce.class, Map.ofEntries(
            Map.entry(Voce.NUCLEI_INCONTRATI, "nucleiIncontrati"),
            Map.entry(Voce.NUCLEI_SERVIZI_PUBBLICI, "nucleiServiziPubblici"),
            Map.entry(Voce.NUCLEI_SERVIZI_PRIVATI, "nucleiServiziPrivati"),
            Map.entry(Voce.DONNE, "donne"),
            Map.entry(Voce.UOMINI, "uomini"),
            Map.entry(Voce.ETA_MINORI, "etaMinori"),
            Map.entry(Voce.ETA_18_29, "eta18a29"),
            Map.entry(Voce.ETA_30_64, "eta30a64"),
            Map.entry(Voce.ETA_DA_65, "etaDa65"),
            Map.entry(Voce.DISABILITA, "disabilita"),
            Map.entry(Voce.PAESI_TERZI, "paesiTerzi"),
            Map.entry(Voce.STRANIERI_MINORANZE, "stranieriMinoranze"),
            Map.entry(Voce.SENZA_DIMORA, "senzaDimora")));
    /** Colonne dopo tipo e conteggio: una per voce, nell'ordine di {@link #ATTRIBUTI}. */
    private static final List<Voce> VOCI_IN_COLONNA = List.copyOf(ATTRIBUTI.keySet());
    private static final int PRIMA_COLONNA_VOCI = 2;

    private final EntityManager entita;

    /**
     * @param entita gestore JPA condiviso della transazione corrente
     */
    public ArchivioSchedeJpa(EntityManager entita) {
        this.entita = entita;
    }

    @Override
    public void registra(Scheda scheda) {
        entita.persist(new SchedaJpa(scheda));
        try {
            entita.flush();
        } catch (ConstraintViolationException ex) {
            if (VINCOLO_TRIMESTRE.equalsIgnoreCase(ex.getConstraintName())) {
                throw new SchedaGiaInviataException();
            }
            throw ex;
        }
    }

    @Override
    public Optional<Scheda> cerca(UUID id) {
        return Optional.ofNullable(entita.find(SchedaJpa.class, id)).map(SchedaJpa::aScheda);
    }

    @Override
    public Optional<SchedaSintesi> bloccaPerRettifica(UUID id) {
        return Optional.ofNullable(entita.find(SchedaJpa.class, id, LockModeType.PESSIMISTIC_WRITE))
                .map(SchedaJpa::aSintesi);
    }

    @Override
    public void rettifica(UUID id, DatiScheda dati, Instant istante) {
        SchedaJpa scheda = Optional.ofNullable(entita.find(SchedaJpa.class, id))
                .orElseThrow(() -> new IllegalStateException("Scheda da rettificare non bloccata"));
        scheda.rettifica(dati, istante);
        entita.flush();
    }

    @Override
    public Optional<Scheda> piuRecente(UUID autoreId) {
        return entita.createQuery(ELENCO_DELL_AUTORE, SchedaJpa.class)
                .setParameter("autore", autoreId)
                .setMaxResults(1)
                .getResultStream().findFirst().map(SchedaJpa::aScheda);
    }

    @Override
    public Optional<Scheda> delTrimestre(UUID autoreId, Trimestre trimestre) {
        return trimestre(entita.createQuery("select s from SchedaJpa s" + DEL_TRIMESTRE + " and s.autoreId = :autore",
                        SchedaJpa.class), trimestre)
                .setParameter("autore", autoreId)
                .getResultStream().findFirst().map(SchedaJpa::aScheda);
    }

    @Override
    public List<SchedaSintesi> perAutore(UUID autoreId, Integer anno, Paginazione pagina) {
        String jpql = anno == null ? ELENCO_DELL_AUTORE : ELENCO_DELL_AUTORE_NELL_ANNO;
        return dellAutore(entita.createQuery(jpql, SchedaJpa.class), autoreId, anno)
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList().stream().map(SchedaJpa::aSintesi).toList();
    }

    @Override
    public long contaPerAutore(UUID autoreId, Integer anno) {
        String jpql = anno == null ? CONTEGGIO_DELL_AUTORE : CONTEGGIO_DELL_AUTORE_NELL_ANNO;
        return dellAutore(entita.createQuery(jpql, Long.class), autoreId, anno).getSingleResult();
    }

    /** Schede di un autore, di un anno se indicato: senza anno la query non lo filtra, invece di un parametro nullo. */
    private static <T> TypedQuery<T> dellAutore(TypedQuery<T> query, UUID autoreId, Integer anno) {
        query.setParameter("autore", autoreId);
        return anno == null ? query : query.setParameter("anno", anno);
    }

    @Override
    public List<Integer> anniPerAutore(UUID autoreId) {
        return entita.createQuery("select distinct s.anno from SchedaJpa s" + DELL_AUTORE + " order by s.anno desc",
                        Integer.class)
                .setParameter("autore", autoreId)
                .getResultList();
    }

    @Override
    public List<Trimestre> trimestriPerAutore(UUID autoreId) {
        return entita.createQuery("select s.anno, s.trimestre from SchedaJpa s" + DELL_AUTORE + PIU_RECENTI_PRIMA,
                        Object[].class)
                .setParameter("autore", autoreId)
                .getResultStream()
                .map(riga -> new Trimestre(((Number) riga[0]).intValue(), ((Number) riga[1]).intValue()))
                .toList();
    }

    @Override
    public List<Integer> anni() {
        return entita.createQuery("select distinct s.anno from SchedaJpa s order by s.anno desc", Integer.class)
                .getResultList();
    }

    @Override
    public List<Scheda> schedeDelTrimestre(Trimestre trimestre, TipoScheda tipo) {
        return trimestre(entita.createQuery("select s from SchedaJpa s" + DEL_TRIMESTRE
                        + " and s.tipo = :tipo order by s.inviataIl, s.id", SchedaJpa.class), trimestre)
                .setParameter("tipo", tipo)
                .getResultList().stream().map(SchedaJpa::aScheda).toList();
    }

    @Override
    public List<SchedaInElenco> inElencoDelTrimestre(Trimestre trimestre, TipoScheda tipo) {
        return trimestre(entita.createQuery("select s.id, s.autoreId, s.inviataIl, s.numeroVersione, s.rettificataIl,"
                        + " s.tipologiaOperatore from SchedaJpa s" + DEL_TRIMESTRE + " and s.tipo = :tipo",
                        Object[].class), trimestre)
                .setParameter("tipo", tipo)
                .getResultList().stream()
                .map(riga -> new SchedaInElenco(new SchedaSintesi((UUID) riga[0], (UUID) riga[1], tipo, trimestre,
                        (Instant) riga[2], new VersioneScheda((Integer) riga[3], (Instant) riga[4])),
                        (TipologiaOperatore) riga[5]))
                .toList();
    }

    @Override
    public TotaliTrimestre totali(Trimestre trimestre) {
        Map<TipoScheda, Somme> perTipo = new EnumMap<>(TipoScheda.class);
        for (Object[] riga : entita.createQuery(sommePerTipo(trimestre)).getResultList()) {
            Map<Voce, Long> voci = new EnumMap<>(Voce.class);
            for (int colonna = 0; colonna < VOCI_IN_COLONNA.size(); colonna++) {
                voci.put(VOCI_IN_COLONNA.get(colonna), ((Number) riga[PRIMA_COLONNA_VOCI + colonna]).longValue());
            }
            perTipo.put((TipoScheda) riga[0], new Somme(((Number) riga[1]).longValue(), voci));
        }
        return new TotaliTrimestre(perTipo, orePerTipologia(trimestre));
    }

    private List<OreTipologia> orePerTipologia(Trimestre trimestre) {
        return trimestre(entita.createQuery("select s.tipologiaOperatore, count(s), sum(s.ore), sum(s.ore * s.costoOrario)"
                        + " from SchedaJpa s" + DEL_TRIMESTRE + " and s.tipo = :tipo"
                        + " group by s.tipologiaOperatore order by s.tipologiaOperatore", Object[].class), trimestre)
                .setParameter("tipo", TipoScheda.OPERATORE)
                .getResultList().stream()
                .map(riga -> new OreTipologia((TipologiaOperatore) riga[0], ((Number) riga[1]).longValue(),
                        euro(riga[2]), euro(riga[3])))
                .toList();
    }

    @Override
    public void bloccaTrimestre(Trimestre trimestre) {
        // Chiave derivata dal periodo: una collisione fa solo attendere l'invio di un altro trimestre.
        long chiave = UUID.nameUUIDFromBytes(("monitoraggio.schede:" + trimestre.anno() + ":" + trimestre.numero())
                .getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        entita.createNativeQuery("select 1 from pg_advisory_xact_lock(:chiave)", Integer.class)
                .setParameter("chiave", chiave)
                .getSingleResult();
    }

    @Override
    public Set<UUID> autoriDelTrimestre(Trimestre trimestre, TipoScheda tipo) {
        return Set.copyOf(trimestre(entita.createQuery("select s.autoreId from SchedaJpa s" + DEL_TRIMESTRE
                        + " and s.tipo = :tipo", UUID.class), trimestre)
                .setParameter("tipo", tipo)
                .getResultList());
    }

    /** Somme del trimestre per tipo di scheda: tipo, conteggio, poi una colonna per voce, come {@link #VOCI_IN_COLONNA}. */
    private CriteriaQuery<Object[]> sommePerTipo(Trimestre trimestre) {
        CriteriaBuilder criteri = entita.getCriteriaBuilder();
        CriteriaQuery<Object[]> query = criteri.createQuery(Object[].class);
        Root<SchedaJpa> s = query.from(SchedaJpa.class);
        List<Selection<?>> colonne = new ArrayList<>(List.of(s.get("tipo"), criteri.count(s)));
        for (Voce voce : VOCI_IN_COLONNA) {
            colonne.add(criteri.sum(s.<Integer>get(ATTRIBUTI.get(voce))));
        }
        return query.multiselect(colonne)
                .where(criteri.equal(s.get("anno"), trimestre.anno()),
                        criteri.equal(s.get("trimestre"), trimestre.numero()))
                .groupBy(s.get("tipo"));
    }

    private static <T> TypedQuery<T> trimestre(TypedQuery<T> query, Trimestre trimestre) {
        return query.setParameter("anno", trimestre.anno()).setParameter("trimestre", trimestre.numero());
    }

    private static BigDecimal euro(Object somma) {
        return somma == null ? BigDecimal.ZERO.setScale(2) : ((BigDecimal) somma).setScale(2, RoundingMode.HALF_UP);
    }
}
