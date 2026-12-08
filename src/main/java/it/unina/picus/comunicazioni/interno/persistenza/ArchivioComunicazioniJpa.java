package it.unina.picus.comunicazioni.interno.persistenza;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.FileSalvato;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.InfoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.NuovoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.PaginaComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.TipoAllegato;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;

/**
 * Salva e legge le comunicazioni, i destinatari e gli allegati nel database condiviso del monolite. Gli elenchi
 * leggono una pagina alla volta, già filtrata dal database, e gli allegati senza il loro contenuto, con poche query
 * per tutte le comunicazioni della pagina.
 */
@Repository
@Transactional
class ArchivioComunicazioniJpa implements ArchivioComunicazioni {

    /** Righe ancora da confermare di tutti i destinatari, in ordine di account. */
    private static final String BLOCCO_NON_CONFERMATI = """
            select destinatario_id from comunicazioni_destinatari
             where comunicazione_id = :comunicazione and confermata_il is null
             order by destinatario_id
               for no key update
            """;

    /** Righe ancora da confermare dei soli account scelti, nello stesso ordine. */
    private static final String BLOCCO_SCELTI = """
            select destinatario_id from comunicazioni_destinatari
             where comunicazione_id = :comunicazione and confermata_il is null
               and destinatario_id in (:destinatari)
             order by destinatario_id
               for no key update
            """;

    private final EntityManager entityManager;
    private final CodaAvvisiEmailJdbc avvisiEmail;
    private final ArchivioAvvisi notifiche;

    ArchivioComunicazioniJpa(EntityManager entityManager, CodaAvvisiEmailJdbc avvisiEmail, ArchivioAvvisi notifiche) {
        this.entityManager = entityManager;
        this.avvisiEmail = avvisiEmail;
        this.notifiche = notifiche;
    }

    @Override
    public void registra(NuovaComunicazione comunicazione) {
        entityManager.persist(new ComunicazioneJpa(comunicazione.id(), comunicazione.mittenteId(),
                comunicazione.titolo(), comunicazione.contenuto(), comunicazione.tipo(), comunicazione.inviataIl(),
                comunicazione.genere()));
        for (UUID destinatario : comunicazione.destinatari()) {
            entityManager.persist(new DestinatarioComunicazioneJpa(comunicazione.id(), destinatario));
        }
        for (NuovoAllegato allegato : comunicazione.allegati()) {
            entityManager.persist(new AllegatoComunicazioneJpa(allegato.id(), comunicazione.id(),
                    allegato.nomeFile(), allegato.tipo().tipoMime(), allegato.contenuto()));
        }
        // Notifiche e avvisi email leggono dal database i destinatari appena registrati: vanno scritti prima.
        entityManager.flush();
        notifiche.registraComunicazione(comunicazione.id(), tipoNotifica(comunicazione.genere()),
                comunicazione.inviataIl());
        avvisiEmail.accoda(comunicazione.id(), comunicazione.inviataIl());
    }

    /**
     * {@inheritDoc}
     *
     * <p>A isolamento {@code READ COMMITTED} un aggiornamento concorrente rilegge la condizione dopo il commit di
     * chi ha scritto per primo. La lettura successiva restituisce il valore salvato con la precisione del database,
     * anche per la prima conferma, e un destinatario già caricato nella stessa transazione viene riletto.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Instant> registraPrimaConferma(UUID comunicazioneId, UUID destinatarioId, Instant istante) {
        entityManager.createQuery("""
                update DestinatarioComunicazioneJpa d set d.confermataIl = :istante
                where d.id.comunicazioneId = :comunicazione and d.id.destinatarioId = :destinatario
                  and d.confermataIl is null
                """)
                .setParameter("istante", istante)
                .setParameter("comunicazione", comunicazioneId)
                .setParameter("destinatario", destinatarioId)
                .executeUpdate();
        Optional<Instant> confermata = entityManager.createQuery("""
                select d.confermataIl from DestinatarioComunicazioneJpa d
                where d.id.comunicazioneId = :comunicazione and d.id.destinatarioId = :destinatario
                """, Instant.class)
                .setParameter("comunicazione", comunicazioneId)
                .setParameter("destinatario", destinatarioId)
                .getResultStream()
                .findFirst();
        rileggiSeCaricato(new DestinatarioComunicazioneJpa.Chiave(comunicazioneId, destinatarioId));
        if (confermata.isPresent()) {
            notifiche.segnaLettaComunicazione(comunicazioneId, destinatarioId, istante);
        }
        return confermata;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OptionalInt sollecitaChiNonHaLetto(UUID comunicazioneId, Instant istante) {
        return sollecita(comunicazioneId, null, istante);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OptionalInt sollecitaChiNonHaLetto(UUID comunicazioneId, Set<UUID> destinatari, Instant istante) {
        return sollecita(comunicazioneId, Set.copyOf(destinatari), istante);
    }

    /**
     * Il promemoria va a chi resta da confermare dopo il blocco, tra gli account scelti se il Banco li indica:
     * notifica e avviso email si rimettono per quegli account e solo per loro.
     *
     * @param soloTra account scelti dal Banco, {@code null} per tutti i destinatari
     */
    private OptionalInt sollecita(UUID comunicazioneId, Set<UUID> soloTra, Instant istante) {
        ComunicazioneJpa comunicazione = entityManager.find(ComunicazioneJpa.class, comunicazioneId);
        if (comunicazione == null) {
            return OptionalInt.empty();
        }
        Set<UUID> daSollecitare = Set.copyOf(bloccaChiNonHaConfermato(comunicazioneId, soloTra));
        if (daSollecitare.isEmpty()) {
            return OptionalInt.of(0);
        }
        int sollecitati = notifiche.sollecitaComunicazione(comunicazioneId, daSollecitare,
                tipoNotifica(comunicazione.getGenere()), istante);
        avvisiEmail.rimettiInCodaNonConfermati(comunicazioneId, daSollecitare, istante);
        return OptionalInt.of(sollecitati);
    }

    /**
     * Blocca, in ordine di account, le righe dei destinatari che non hanno ancora confermato, con lo stesso lock che
     * prende la conferma sulla propria riga. Una conferma in corso finisce prima e il suo destinatario esce dal
     * promemoria; una conferma che arriva dopo aspetta il promemoria e segna letta la notifica appena riattivata. A
     * {@code READ COMMITTED} le istruzioni successive rileggono la condizione con i lock già presi. Con gli account
     * scelti dal Banco si bloccano solo le loro righe: un promemoria a pochi non aspetta le conferme degli altri e non
     * le trattiene; senza account scelti non si blocca nulla.
     *
     * @param soloTra account scelti dal Banco, {@code null} per tutti i destinatari
     * @return i destinatari bloccati, che non hanno ancora confermato
     */
    private List<UUID> bloccaChiNonHaConfermato(UUID comunicazioneId, Set<UUID> soloTra) {
        if (soloTra != null && soloTra.isEmpty()) {
            return List.of();
        }
        Query blocco = entityManager.createNativeQuery(soloTra == null ? BLOCCO_NON_CONFERMATI : BLOCCO_SCELTI)
                .setParameter("comunicazione", comunicazioneId);
        if (soloTra != null) {
            blocco.setParameter("destinatari", soloTra);
        }
        List<?> righe = blocco.getResultList();
        return righe.stream().map(UUID.class::cast).toList();
    }

    private static TipoAvviso tipoNotifica(GenereComunicazione genere) {
        return genere == GenereComunicazione.PROMEMORIA ? TipoAvviso.PROMEMORIA_RICEVUTO
                : TipoAvviso.COMUNICAZIONE_RICEVUTA;
    }

    /** L'aggiornamento non passa dal contesto di persistenza: un destinatario già caricato va riletto. */
    private void rileggiSeCaricato(DestinatarioComunicazioneJpa.Chiave chiave) {
        DestinatarioComunicazioneJpa riferimento = entityManager.getReference(DestinatarioComunicazioneJpa.class, chiave);
        if (entityManager.getEntityManagerFactory().getPersistenceUnitUtil().isLoaded(riferimento)) {
            entityManager.refresh(riferimento);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public long contaDaConfermare(UUID destinatarioId) {
        return entityManager.createQuery("""
                select count(d) from DestinatarioComunicazioneJpa d
                where d.id.destinatarioId = :account and d.confermataIl is null
                """, Long.class).setParameter("account", destinatarioId).getSingleResult();
    }

    @Override
    @Transactional(readOnly = true)
    public PaginaComunicazioni elencoInviate(FiltroComunicazioni filtro) {
        CriteriaBuilder criteri = entityManager.getCriteriaBuilder();
        CondizioniElenco condizioni = new CondizioniElenco(criteri, filtro);
        CriteriaQuery<ComunicazioneJpa> elenco = criteri.createQuery(ComunicazioneJpa.class);
        Root<ComunicazioneJpa> comunicazione = condizioni.perInviate(elenco);
        List<ComunicazioneJpa> comunicazioni = leggiPagina(elenco.select(comunicazione), comunicazione, filtro);

        CriteriaQuery<Long> conteggio = criteri.createQuery(Long.class);
        Root<ComunicazioneJpa> daContare = condizioni.perInviate(conteggio);
        return pagina(filtro, componi(comunicazioni, Map.of(), true), conteggio.select(criteri.count(daContare)));
    }

    @Override
    @Transactional(readOnly = true)
    public PaginaComunicazioni elencoRicevute(UUID destinatarioId, FiltroComunicazioni filtro) {
        CriteriaBuilder criteri = entityManager.getCriteriaBuilder();
        CondizioniElenco condizioni = new CondizioniElenco(criteri, filtro);
        CriteriaQuery<Tuple> elenco = criteri.createTupleQuery();
        Root<DestinatarioComunicazioneJpa> destinatario = elenco.from(DestinatarioComunicazioneJpa.class);
        Root<ComunicazioneJpa> ricevuta = condizioni.perRicevute(elenco, destinatario, destinatarioId);
        var confermataIl = destinatario.<Instant>get("confermataIl");
        List<Tuple> righe = leggiPagina(elenco.select(criteri.tuple(ricevuta, confermataIl)), ricevuta, filtro);
        List<ComunicazioneJpa> comunicazioni = new ArrayList<>();
        Map<UUID, Instant> conferme = new HashMap<>();
        for (Tuple riga : righe) {
            ComunicazioneJpa comunicazione = riga.get(ricevuta);
            comunicazioni.add(comunicazione);
            conferme.put(comunicazione.getId(), riga.get(confermataIl));
        }

        CriteriaQuery<Long> conteggio = criteri.createQuery(Long.class);
        Root<DestinatarioComunicazioneJpa> destinatarioConteggio = conteggio.from(DestinatarioComunicazioneJpa.class);
        Root<ComunicazioneJpa> daContare = condizioni.perRicevute(conteggio, destinatarioConteggio, destinatarioId);
        return pagina(filtro, componi(comunicazioni, conferme, false), conteggio.select(criteri.count(daContare)));
    }

    /** A parità di istante ordina per identificativo, per mantenere lo stesso ordine tra le pagine. */
    private <T> List<T> leggiPagina(CriteriaQuery<T> elenco, Root<ComunicazioneJpa> comunicazione,
            FiltroComunicazioni filtro) {
        CriteriaBuilder criteri = entityManager.getCriteriaBuilder();
        elenco.orderBy(criteri.desc(comunicazione.get("inviataIl")), criteri.asc(comunicazione.get("id")));
        return entityManager.createQuery(elenco)
                .setFirstResult(filtro.primo()).setMaxResults(FiltroComunicazioni.DIMENSIONE_PAGINA).getResultList();
    }

    /** Il totale serve alla pagina per sapere se ci sono altre comunicazioni oltre quelle mostrate. */
    private PaginaComunicazioni pagina(FiltroComunicazioni filtro, List<ComunicazioneSalvata> elementi,
            CriteriaQuery<Long> conteggio) {
        long totale = entityManager.createQuery(conteggio).getSingleResult();
        return new PaginaComunicazioni(elementi, filtro.pagina(), FiltroComunicazioni.DIMENSIONE_PAGINA, totale);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ComunicazioneSalvata> cerca(UUID comunicazioneId, UUID lettoreId) {
        ComunicazioneJpa comunicazione = entityManager.find(ComunicazioneJpa.class, comunicazioneId);
        if (comunicazione == null) {
            return Optional.empty();
        }
        DestinatarioComunicazioneJpa lettore = entityManager.find(DestinatarioComunicazioneJpa.class,
                new DestinatarioComunicazioneJpa.Chiave(comunicazioneId, lettoreId));
        Map<UUID, Instant> conferme = new HashMap<>();
        if (lettore != null) {
            conferme.put(comunicazioneId, lettore.getConfermataIl());
        }
        return componi(List.of(comunicazione), conferme, false).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> destinatari(UUID comunicazioneId) {
        return Set.copyOf(entityManager.createQuery("""
                select d.id.destinatarioId from DestinatarioComunicazioneJpa d
                where d.id.comunicazioneId = :comunicazione
                """, UUID.class).setParameter("comunicazione", comunicazioneId).getResultList());
    }

    /**
     * {@inheritDoc}
     *
     * <p>Il join esterno distingue una comunicazione senza destinatari da un identificativo assente,
     * senza caricare testo o allegati.
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<List<RicezioneDestinatario>> ricezioni(UUID comunicazioneId) {
        List<RicezioneDestinatario> righe = entityManager.createQuery("""
                select d.id.destinatarioId, d.confermataIl from ComunicazioneJpa c
                left join DestinatarioComunicazioneJpa d on d.id.comunicazioneId = c.id
                where c.id = :comunicazione
                """, RicezioneDestinatario.class).setParameter("comunicazione", comunicazioneId).getResultList();
        if (righe.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(righe.stream().filter(riga -> riga.destinatarioId() != null).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> comunicazioneDellAllegato(UUID allegatoId) {
        return entityManager.createQuery(
                "select a.comunicazioneId from AllegatoComunicazioneJpa a where a.id = :allegato", UUID.class)
                .setParameter("allegato", allegatoId).getResultStream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FileSalvato> allegato(UUID allegatoId) {
        return Optional.ofNullable(entityManager.find(AllegatoComunicazioneJpa.class, allegatoId))
                .map(allegato -> new FileSalvato(allegato.getComunicazioneId(), allegato.getNomeFile(),
                        TipoAllegato.daTipoMime(allegato.getTipoMime()).orElseThrow(), allegato.getContenuto()));
    }

    /**
     * Aggiunge a ogni comunicazione i suoi allegati, il numero di destinatari e, per il mittente, il numero di
     * conferme, con una query per tipo di dato.
     *
     * @param conferme conferma di chi consulta, per comunicazione
     * @param perMittente se aggiungere le conferme di tutti i destinatari, che solo il Banco vede
     */
    private List<ComunicazioneSalvata> componi(List<ComunicazioneJpa> comunicazioni, Map<UUID, Instant> conferme,
            boolean perMittente) {
        if (comunicazioni.isEmpty()) {
            return List.of();
        }
        List<UUID> id = comunicazioni.stream().map(ComunicazioneJpa::getId).toList();
        Map<UUID, List<InfoAllegato>> allegati = allegatiDi(id);
        Map<UUID, Ricezioni> ricezioni = ricezioniDi(id);
        return comunicazioni.stream().map(c -> {
            Ricezioni ricezione = ricezioni.getOrDefault(c.getId(), Ricezioni.NESSUNA);
            return new ComunicazioneSalvata(c.getId(), c.getTitolo(), c.getTesto(), c.getTipoDestinatari(),
                    c.getGenere(), c.getInviataIl(), allegati.getOrDefault(c.getId(), List.of()),
                    ricezione.destinatari(), conferme.get(c.getId()), perMittente ? ricezione.confermate() : null);
        }).toList();
    }

    private Map<UUID, List<InfoAllegato>> allegatiDi(List<UUID> comunicazioni) {
        List<Object[]> righe = entityManager.createQuery("""
                select a.comunicazioneId, a.id, a.nomeFile, a.tipoMime, a.dimensioneByte
                from AllegatoComunicazioneJpa a where a.comunicazioneId in :comunicazioni
                order by a.nomeFile, a.id
                """, Object[].class).setParameter("comunicazioni", comunicazioni).getResultList();
        Map<UUID, List<InfoAllegato>> allegati = new LinkedHashMap<>();
        for (Object[] riga : righe) {
            allegati.computeIfAbsent((UUID) riga[0], chiave -> new ArrayList<>()).add(new InfoAllegato(
                    (UUID) riga[1], (String) riga[2], TipoAllegato.daTipoMime((String) riga[3]).orElseThrow(),
                    (Long) riga[4]));
        }
        return allegati;
    }

    /** Destinatari e conferme di ogni comunicazione nella stessa query. */
    private Map<UUID, Ricezioni> ricezioniDi(List<UUID> comunicazioni) {
        return entityManager.createQuery("""
                select d.id.comunicazioneId, count(d), count(d.confermataIl) from DestinatarioComunicazioneJpa d
                where d.id.comunicazioneId in :comunicazioni group by d.id.comunicazioneId
                """, Object[].class).setParameter("comunicazioni", comunicazioni).getResultList().stream()
                .collect(Collectors.toMap(riga -> (UUID) riga[0],
                        riga -> new Ricezioni(((Long) riga[1]).intValue(), ((Long) riga[2]).intValue())));
    }

    private record Ricezioni(int destinatari, int confermate) {
        static final Ricezioni NESSUNA = new Ricezioni(0, 0);
    }
}
