package it.unina.picus.comunicazioni.interno.persistenza;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.FileSalvato;
import it.unina.picus.comunicazioni.interno.dominio.FiltroComunicazioni;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.comunicazioni.interno.dominio.InfoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.NuovoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.RiscontroLettura;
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

    ArchivioComunicazioniJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void registra(NuovaComunicazione comunicazione) {
        entityManager.persist(new ComunicazioneJpa(comunicazione.id(), comunicazione.mittenteId(),
                comunicazione.titolo(), comunicazione.contenuto(), comunicazione.tipo(), comunicazione.inviataIl(),
                comunicazione.genere(), comunicazione.formato()));
        for (NuovoAllegato allegato : comunicazione.allegati()) {
            entityManager.persist(new AllegatoComunicazioneJpa(allegato.id(), comunicazione.id(),
                    allegato.nomeFile(), allegato.tipo().tipoMime(), allegato.contenuto()));
        }
        // I destinatari si scrivono fuori da JPA, tutti insieme, e fanno riferimento alla comunicazione. Notifiche e
        // avvisi email, registrati dopo, li leggono nella stessa transazione.
        entityManager.flush();
        entityManager.createNativeQuery("""
                insert into comunicazioni_destinatari (comunicazione_id, destinatario_id)
                select :comunicazione, destinatario from unnest(:destinatari) destinatario
                """).setParameter("comunicazione", comunicazione.id())
                .setParameter("destinatari", comunicazione.destinatari().toArray(UUID[]::new))
                .executeUpdate();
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
    public Optional<RiscontroLettura> registraPrimaConferma(UUID comunicazioneId, UUID destinatarioId,
            Instant istante, boolean allApertura) {
        entityManager.createQuery("""
                update DestinatarioComunicazioneJpa d set d.confermataIl = :istante,
                       d.confermataAllApertura = :allApertura
                where d.id.comunicazioneId = :comunicazione and d.id.destinatarioId = :destinatario
                  and d.confermataIl is null
                """)
                .setParameter("istante", istante)
                .setParameter("allApertura", allApertura)
                .setParameter("comunicazione", comunicazioneId)
                .setParameter("destinatario", destinatarioId)
                .executeUpdate();
        Optional<RiscontroLettura> confermata = riscontro(comunicazioneId, destinatarioId);
        rileggiSeCaricato(new DestinatarioComunicazioneJpa.Chiave(comunicazioneId, destinatarioId));
        return confermata;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Legge con una query e non dal contesto di persistenza: dopo l'aggiornamento della prima conferma vede il
     * valore salvato.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<RiscontroLettura> riscontro(UUID comunicazioneId, UUID destinatarioId) {
        return entityManager.createQuery("""
                select d.confermataIl, d.confermataAllApertura from DestinatarioComunicazioneJpa d
                where d.id.comunicazioneId = :comunicazione and d.id.destinatarioId = :destinatario
                """, Object[].class)
                .setParameter("comunicazione", comunicazioneId)
                .setParameter("destinatario", destinatarioId)
                .getResultStream()
                .findFirst()
                .map(riga -> new RiscontroLettura((Instant) riga[0], (Boolean) riga[1]));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<NonConfermati> bloccaChiNonHaLetto(UUID comunicazioneId, Set<UUID> soloTra) {
        ComunicazioneJpa comunicazione = entityManager.find(ComunicazioneJpa.class, comunicazioneId);
        if (comunicazione == null) {
            return Optional.empty();
        }
        Set<UUID> scelti = soloTra == null ? null : Set.copyOf(soloTra);
        return Optional.of(new NonConfermati(comunicazione.getGenere(),
                Set.copyOf(bloccaChiNonHaConfermato(comunicazioneId, scelti))));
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
    public Pagina<ComunicazioneSalvata> elencoInviate(FiltroComunicazioni filtro, Paginazione paginazione) {
        CriteriaBuilder criteri = entityManager.getCriteriaBuilder();
        CondizioniElenco condizioni = new CondizioniElenco(criteri, filtro);
        CriteriaQuery<ComunicazioneJpa> elenco = criteri.createQuery(ComunicazioneJpa.class);
        Root<ComunicazioneJpa> comunicazione = condizioni.perInviate(elenco);
        List<ComunicazioneJpa> comunicazioni = leggiPagina(elenco.select(comunicazione), comunicazione, paginazione);

        CriteriaQuery<Long> conteggio = criteri.createQuery(Long.class);
        Root<ComunicazioneJpa> daContare = condizioni.perInviate(conteggio);
        return pagina(paginazione, componi(comunicazioni, Map.of(), true), conteggio.select(criteri.count(daContare)));
    }

    @Override
    @Transactional(readOnly = true)
    public Pagina<ComunicazioneSalvata> elencoRicevute(UUID destinatarioId, FiltroComunicazioni filtro,
            Paginazione paginazione) {
        CriteriaBuilder criteri = entityManager.getCriteriaBuilder();
        CondizioniElenco condizioni = new CondizioniElenco(criteri, filtro);
        CriteriaQuery<Tuple> elenco = criteri.createTupleQuery();
        Root<DestinatarioComunicazioneJpa> destinatario = elenco.from(DestinatarioComunicazioneJpa.class);
        Root<ComunicazioneJpa> ricevuta = condizioni.perRicevute(elenco, destinatario, destinatarioId);
        var confermataIl = destinatario.<Instant>get("confermataIl");
        var allApertura = destinatario.<Boolean>get("confermataAllApertura");
        List<Tuple> righe = leggiPagina(elenco.select(criteri.tuple(ricevuta, confermataIl, allApertura)), ricevuta,
                paginazione);
        List<ComunicazioneJpa> comunicazioni = new ArrayList<>();
        Map<UUID, RiscontroLettura> conferme = new HashMap<>();
        for (Tuple riga : righe) {
            ComunicazioneJpa comunicazione = riga.get(ricevuta);
            comunicazioni.add(comunicazione);
            conferme.put(comunicazione.getId(), new RiscontroLettura(riga.get(confermataIl), riga.get(allApertura)));
        }

        CriteriaQuery<Long> conteggio = criteri.createQuery(Long.class);
        Root<DestinatarioComunicazioneJpa> destinatarioConteggio = conteggio.from(DestinatarioComunicazioneJpa.class);
        Root<ComunicazioneJpa> daContare = condizioni.perRicevute(conteggio, destinatarioConteggio, destinatarioId);
        return pagina(paginazione, componi(comunicazioni, conferme, false),
                conteggio.select(criteri.count(daContare)));
    }

    /** A parità di istante ordina per identificativo, per mantenere lo stesso ordine tra le pagine. */
    private <T> List<T> leggiPagina(CriteriaQuery<T> elenco, Root<ComunicazioneJpa> comunicazione,
            Paginazione paginazione) {
        CriteriaBuilder criteri = entityManager.getCriteriaBuilder();
        elenco.orderBy(criteri.desc(comunicazione.get("inviataIl")), criteri.asc(comunicazione.get("id")));
        return entityManager.createQuery(elenco)
                .setFirstResult(paginazione.primo()).setMaxResults(paginazione.dimensione()).getResultList();
    }

    /** Il totale serve alla pagina per sapere se ci sono altre comunicazioni oltre quelle mostrate. */
    private Pagina<ComunicazioneSalvata> pagina(Paginazione paginazione, List<ComunicazioneSalvata> elementi,
            CriteriaQuery<Long> conteggio) {
        return Pagina.letta(elementi, paginazione, () -> entityManager.createQuery(conteggio).getSingleResult());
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
        Map<UUID, RiscontroLettura> conferme = new HashMap<>();
        if (lettore != null) {
            conferme.put(comunicazioneId, new RiscontroLettura(lettore.getConfermataIl(),
                    lettore.isConfermataAllApertura()));
        }
        return componi(List.of(comunicazione), conferme, false).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> destinatarioTra(UUID comunicazioneId, UUID accountId) {
        return Set.copyOf(entityManager.createQuery("""
                select d.id.destinatarioId from DestinatarioComunicazioneJpa d
                where d.id.comunicazioneId = :comunicazione and d.id.destinatarioId = :account
                """, UUID.class).setParameter("comunicazione", comunicazioneId).setParameter("account", accountId)
                .getResultList());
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
        // Una proiezione, non l'entità: i byte letti non restano nel contesto di persistenza e passano al file così.
        return entityManager.createQuery("""
                select a.comunicazioneId, a.nomeFile, a.tipoMime, a.contenuto from AllegatoComunicazioneJpa a
                 where a.id = :id
                """, Object[].class).setParameter("id", allegatoId).getResultStream().findFirst()
                .map(riga -> new FileSalvato((UUID) riga[0], (String) riga[1],
                        TipoAllegato.daTipoMime((String) riga[2]).orElseThrow(), (byte[]) riga[3]));
    }

    /**
     * Aggiunge a ogni comunicazione i suoi allegati, il numero di destinatari e, per il mittente, il numero di
     * conferme, con una query per tipo di dato.
     *
     * @param conferme conferma di chi consulta, per comunicazione
     * @param perMittente se aggiungere le conferme di tutti i destinatari, che solo il Banco vede
     */
    private List<ComunicazioneSalvata> componi(List<ComunicazioneJpa> comunicazioni,
            Map<UUID, RiscontroLettura> conferme, boolean perMittente) {
        if (comunicazioni.isEmpty()) {
            return List.of();
        }
        List<UUID> id = comunicazioni.stream().map(ComunicazioneJpa::getId).toList();
        Map<UUID, List<InfoAllegato>> allegati = allegatiDi(id);
        Map<UUID, Ricezioni> ricezioni = ricezioniDi(id);
        return comunicazioni.stream().map(c -> {
            Ricezioni ricezione = ricezioni.getOrDefault(c.getId(), Ricezioni.NESSUNA);
            RiscontroLettura conferma = conferme.getOrDefault(c.getId(), RiscontroLettura.NESSUNO);
            return new ComunicazioneSalvata(c.getId(), c.getTitolo(), c.getTesto(), c.getFormatoTesto(),
                    c.getTipoDestinatari(), c.getGenere(), c.getInviataIl(), allegati.getOrDefault(c.getId(), List.of()),
                    ricezione.destinatari(), conferma.confermataIl(), conferma.allApertura(),
                    perMittente ? ricezione.confermate() : null);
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
