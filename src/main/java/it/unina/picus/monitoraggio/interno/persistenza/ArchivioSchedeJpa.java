package it.unina.picus.monitoraggio.interno.persistenza;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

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
import it.unina.picus.monitoraggio.interno.dominio.OreFigura;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException;
import it.unina.picus.monitoraggio.interno.dominio.SchedaInElenco;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.TotaleFigura;
import it.unina.picus.monitoraggio.interno.dominio.TotaliTrimestre.Somme;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.VersioneScheda;
import it.unina.picus.monitoraggio.interno.dominio.Voce;
import it.unina.picus.shared.MappaCompleta;
import it.unina.picus.shared.Paginazione;

/**
 * Adattatore JPA dell'archivio delle schede. Il vincolo unico su autore e trimestre arbitra gli invii concorrenti. Le
 * figure professionali di una scheda stanno in {@code monitoraggio_schede_figure} e si leggono insieme per tutte le
 * schede di un elenco, con il nome che hanno oggi.
 */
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
    /** Figure di un gruppo di schede con il loro nome, nell'ordine dell'elenco del Banco. */
    private static final String FIGURE_DELLE_SCHEDE = "select v.schedaId, v.figuraId, f.nome, v.ore"
            + " from OreFiguraJpa v, FiguraJpa f where f.id = v.figuraId and v.schedaId in :schede"
            + " order by f.posizione, f.nome";
    private static final String SCHEDE_DEL_TRIMESTRE =
            " and s.anno = :anno and s.trimestre = :trimestre and s.tipo = :tipo";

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
        UUID id = scheda.sintesi().id();
        scheda.dati().figure().forEach(figura -> entita.persist(new OreFiguraJpa(id, figura.figura(), figura.ore())));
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
        return Optional.ofNullable(entita.find(SchedaJpa.class, id)).map(this::conFigure);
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
        sostituisciFigure(id, dati.figure());
        entita.flush();
    }

    /** Le figure che restano cambiano solo le ore: la chiave della riga non si riscrive. */
    private void sostituisciFigure(UUID schedaId, List<OreFigura> figure) {
        Map<UUID, OreFiguraJpa> salvate = entita.createQuery("select v from OreFiguraJpa v where v.schedaId = :scheda",
                        OreFiguraJpa.class)
                .setParameter("scheda", schedaId)
                .getResultStream().collect(Collectors.toMap(OreFiguraJpa::figuraId, Function.identity()));
        for (OreFigura figura : figure) {
            OreFiguraJpa salvata = salvate.remove(figura.figura());
            if (salvata == null) {
                entita.persist(new OreFiguraJpa(schedaId, figura.figura(), figura.ore()));
            } else {
                salvata.cambiaOre(figura.ore());
            }
        }
        salvate.values().forEach(entita::remove);
    }

    @Override
    public Optional<Scheda> piuRecente(UUID autoreId) {
        return entita.createQuery(ELENCO_DELL_AUTORE, SchedaJpa.class)
                .setParameter("autore", autoreId)
                .setMaxResults(1)
                .getResultStream().findFirst().map(this::conFigure);
    }

    @Override
    public Optional<Scheda> delTrimestre(UUID autoreId, Trimestre trimestre) {
        return trimestre(entita.createQuery("select s from SchedaJpa s" + DEL_TRIMESTRE + " and s.autoreId = :autore",
                        SchedaJpa.class), trimestre)
                .setParameter("autore", autoreId)
                .getResultStream().findFirst().map(this::conFigure);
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
        List<SchedaJpa> schede = trimestre(entita.createQuery("select s from SchedaJpa s" + DEL_TRIMESTRE
                        + " and s.tipo = :tipo order by s.inviataIl, s.id", SchedaJpa.class), trimestre)
                .setParameter("tipo", tipo)
                .getResultList();
        Map<UUID, List<OreFigura>> figure = figureDi(schede.stream().map(SchedaJpa::id).toList());
        return schede.stream()
                .map(scheda -> scheda.aScheda(figure.getOrDefault(scheda.id(), List.of())))
                .toList();
    }

    @Override
    public List<SchedaInElenco> inElencoDelTrimestre(Trimestre trimestre, TipoScheda tipo) {
        Map<UUID, List<String>> nomi = new HashMap<>();
        trimestre(entita.createQuery("select v.schedaId, f.nome from OreFiguraJpa v, FiguraJpa f, SchedaJpa s"
                        + " where f.id = v.figuraId and s.id = v.schedaId" + SCHEDE_DEL_TRIMESTRE
                        + " order by f.posizione, f.nome", Object[].class), trimestre)
                .setParameter("tipo", tipo)
                .getResultStream()
                .forEach(riga -> nomi.computeIfAbsent((UUID) riga[0], id -> new ArrayList<>()).add((String) riga[1]));
        return trimestre(entita.createQuery("select s.id, s.autoreId, s.inviataIl, s.numeroVersione, s.rettificataIl"
                        + " from SchedaJpa s" + DEL_TRIMESTRE + " and s.tipo = :tipo", Object[].class), trimestre)
                .setParameter("tipo", tipo)
                .getResultList().stream()
                .map(riga -> new SchedaInElenco(new SchedaSintesi((UUID) riga[0], (UUID) riga[1], tipo, trimestre,
                        (Instant) riga[2], new VersioneScheda((Integer) riga[3], (Instant) riga[4])),
                        nomi.getOrDefault((UUID) riga[0], List.of())))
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
        return new TotaliTrimestre(perTipo, orePerFigura(trimestre));
    }

    /**
     * Ore e costo per figura, nell'ordine dell'elenco: ogni figura attiva, anche senza schede, e ogni figura
     * disattivata che una scheda del trimestre dichiara. Il costo di una figura somma le sue ore per il costo orario
     * di ogni scheda.
     */
    private List<TotaleFigura> orePerFigura(Trimestre trimestre) {
        Map<UUID, TotaleFigura> sommate = new HashMap<>();
        trimestre(entita.createQuery("select v.figuraId, f.nome, count(v), sum(v.ore), sum(v.ore * s.costoOrario)"
                        + " from OreFiguraJpa v, FiguraJpa f, SchedaJpa s where f.id = v.figuraId and s.id = v.schedaId"
                        + SCHEDE_DEL_TRIMESTRE + " group by v.figuraId, f.nome", Object[].class), trimestre)
                .setParameter("tipo", TipoScheda.OPERATORE)
                .getResultStream()
                .forEach(riga -> sommate.put((UUID) riga[0], new TotaleFigura((UUID) riga[0], (String) riga[1],
                        ((Number) riga[2]).longValue(), euro(riga[3]), euro(riga[4]))));
        return entita.createQuery(CatalogoFigureJpa.IN_ORDINE, FiguraJpa.class).getResultStream()
                .map(FiguraJpa::aFigura)
                .filter(figura -> figura.attiva() || sommate.containsKey(figura.id()))
                .map(figura -> sommate.getOrDefault(figura.id(), TotaleFigura.nessuna(figura)))
                .toList();
    }

    private Scheda conFigure(SchedaJpa scheda) {
        UUID id = scheda.id();
        return scheda.aScheda(figureDi(List.of(id)).getOrDefault(id, List.of()));
    }

    /** Le figure di ogni scheda, lette in una sola query; una scheda senza figure, come quella di un'OPT, manca. */
    private Map<UUID, List<OreFigura>> figureDi(Collection<UUID> schede) {
        if (schede.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<OreFigura>> figure = new HashMap<>();
        entita.createQuery(FIGURE_DELLE_SCHEDE, Object[].class)
                .setParameter("schede", schede)
                .getResultStream()
                .forEach(riga -> figure.computeIfAbsent((UUID) riga[0], id -> new ArrayList<>())
                        .add(new OreFigura((UUID) riga[1], (String) riga[2], ((BigDecimal) riga[3]).setScale(2))));
        return figure;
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
