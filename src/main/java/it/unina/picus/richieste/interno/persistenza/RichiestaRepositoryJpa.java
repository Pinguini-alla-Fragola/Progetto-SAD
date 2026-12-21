package it.unina.picus.richieste.interno.persistenza;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.CaricoErogatore;
import it.unina.picus.richieste.interno.dominio.EsitoArchiviato;
import it.unina.picus.richieste.interno.dominio.FiltroArchivio;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste;
import it.unina.picus.richieste.interno.dominio.ImprontaDescrizione;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.richieste.interno.dominio.StatoPratica;
import it.unina.picus.shared.LetturaConLock;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.QueryHql;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import org.hibernate.query.TypedParameterValue;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Collection;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import java.util.Map;
import java.util.HashMap;

/** Adattatore PostgreSQL/JPA; il vincolo univoco coordina anche processi applicativi diversi. */
@Repository
class RichiestaRepositoryJpa implements RichiestaRepository {
    private static final Set<StatoRichiesta> CODA_BANCO = StatiPratica.codici(StatoPratica::inCodaBanco);
    /** Nomi degli stati che aspettano il Banco, per la query nativa del contatore. */
    private static final List<String> DA_PRENDERE_IN_CARICO = StatiPratica.codici(
            stato -> stato.azioniAmmesse().contains(AzioneRichiesta.PRENDI_IN_CARICO)).stream().map(Enum::name).toList();
    private static final Set<StatoRichiesta> ESITI = StatiPratica.codici(StatoPratica::esito);
    private static final Set<StatoRichiesta> ANNULLABILI_PER_REVOCA =
            StatiPratica.codici(StatoPratica::annullabilePerRevocaErogatore);
    private static final Set<StatoRichiesta> IN_TRATTATIVA = StatiPratica.codici(StatoPratica::consenteTrattativa);
    private static final Set<StatoRichiesta> CON_APPUNTAMENTO = StatiPratica.codici(StatoPratica::appuntamentoInVigore);

    private final EntityManager entityManager;

    public RichiestaRepositoryJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public List<RichiestaDiMisura> cercaPerAggiornamentoDaErogatore(UUID erogatoreId) {
        if (erogatoreId == null) {
            return List.of();
        }
        var giaCaricate = LetturaConLock.gestite(entityManager, RichiestaJpa.class);
        var entita = entityManager.createQuery("""
                select r from RichiestaJpa r
                where r.erogatoreId = :erogatore
                  and r.stato in :stati
                order by r.id
                """, RichiestaJpa.class)
                .setParameter("erogatore", erogatoreId)
                .setParameter("stati", ANNULLABILI_PER_REVOCA)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
        entita.stream().filter(r -> giaCaricate.contains(r.getId()))
                .forEach(r -> entityManager.refresh(r, LockModeType.PESSIMISTIC_WRITE));
        return entita.stream().map(RichiestaJpa::aDominio).toList();
    }
    @Override
    public RichiestaDiMisura registra(RichiestaDiMisura richiesta) {
        return inserisci(richiesta, null);
    }

    @Override
    public RichiestaDiMisura registra(RichiestaDiMisura richiesta, ImprontaDescrizione impronta) {
        return inserisci(richiesta, impronta.valore());
    }

    private RichiestaDiMisura inserisci(RichiestaDiMisura richiesta, byte[] impronta) {
        int inserite = entityManager.createNativeQuery("""
                insert into richieste
                    (id, titolare_id, misura_id, tipo_destinatario, comune_codice,
                     description, inviata_il, stato, riferimento_invio, persone_nucleo, impronta_descrizione)
                values (:id, :titolare, :misura, :tipo, :comune, :descrizione, :inviata, :stato, :riferimento,
                        :persone, :impronta)
                on conflict (titolare_id, riferimento_invio) do nothing
                """)
                .setParameter("id", richiesta.id())
                .setParameter("titolare", richiesta.titolareId())
                .setParameter("misura", richiesta.misuraId())
                .setParameter("tipo", richiesta.tipoDestinatario().name())
                .setParameter("comune", richiesta.comuneCodice())
                .setParameter("descrizione", richiesta.description())
                .setParameter("inviata", richiesta.inviataIl())
                .setParameter("stato", richiesta.stato().name())
                .setParameter("riferimento", richiesta.riferimentoInvio())
                .setParameter("persone", richiesta.personeNucleo())
                .setParameter("impronta", new TypedParameterValue<>(StandardBasicTypes.BINARY, impronta))
                .executeUpdate();
        if (inserite == 1) {
            registraTransizione(richiesta.id(), null, richiesta.stato(), OrigineTransizione.invio(richiesta));
            return richiesta;
        }
        // READ COMMITTED: dopo il conflitto il secondo comando vede l'invio già committato.
        return cercaPerInvio(richiesta.titolareId(), richiesta.riferimentoInvio())
                .orElseThrow(() -> new IllegalStateException("Impossibile registrare l'invio"));
    }

    @Override
    public Optional<ImprontaDescrizione> cercaImprontaDescrizione(UUID richiestaId) {
        return entityManager.createNativeQuery("""
                select impronta_descrizione from richieste where id = :id and impronta_descrizione is not null
                """, byte[].class)
                .setParameter("id", richiestaId)
                .getResultStream().findFirst().map(valore -> new ImprontaDescrizione((byte[]) valore));
    }

    @Override
    public void bloccaRiferimentoPerRegistrazione(UUID titolareId, UUID riferimentoInvio) {
        // Condiviso: i ritenti concorrenti dello stesso invio restano ordinati dai lock del catalogo, come prima.
        bloccaRiferimento("select 1 from pg_advisory_xact_lock_shared(:chiave)", titolareId, riferimentoInvio);
    }

    @Override
    public void bloccaRiferimentoPerRifiuto(UUID titolareId, UUID riferimentoInvio) {
        bloccaRiferimento("select 1 from pg_advisory_xact_lock(:chiave)", titolareId, riferimentoInvio);
    }

    private void bloccaRiferimento(String istruzione, UUID titolareId, UUID riferimentoInvio) {
        // Chiave del lock derivata da OPT e riferimento: una collisione fa solo attendere un altro invio.
        long chiave = UUID.nameUUIDFromBytes(("richieste.invio:" + titolareId + ":" + riferimentoInvio)
                .getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        entityManager.createNativeQuery(istruzione, Integer.class)
                .setParameter("chiave", chiave)
                .getSingleResult();
    }

    @Override
    public void registraRifiutoInvio(UUID titolareId, UUID riferimentoInvio, Instant istante) {
        entityManager.createNativeQuery("""
                insert into richieste_invii_rifiutati (titolare_id, riferimento_invio, rifiutato_il)
                values (:titolare, :riferimento, :istante)
                on conflict (titolare_id, riferimento_invio) do nothing
                """)
                .setParameter("titolare", titolareId)
                .setParameter("riferimento", riferimentoInvio)
                .setParameter("istante", istante)
                .executeUpdate();
    }

    @Override
    public boolean invioRifiutato(UUID titolareId, UUID riferimentoInvio) {
        return !entityManager.createNativeQuery("""
                select 1 from richieste_invii_rifiutati
                where titolare_id = :titolare and riferimento_invio = :riferimento
                """, Integer.class)
                .setParameter("titolare", titolareId)
                .setParameter("riferimento", riferimentoInvio)
                .getResultList().isEmpty();
    }

    @Override
    public Optional<RichiestaDiMisura> cercaPerId(UUID id) {
        return Optional.ofNullable(entityManager.find(RichiestaJpa.class, id)).map(RichiestaJpa::aDominio);
    }

    @Override
    public List<RichiestaDiMisura> cercaPerIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return entityManager.createQuery("select r from RichiestaJpa r where r.id in :ids", RichiestaJpa.class)
                .setParameter("ids", Set.copyOf(ids))
                .getResultList().stream().map(RichiestaJpa::aDominio).toList();
    }

    @Override
    public boolean esiste(UUID id) {
        return !entityManager.createQuery("select r.id from RichiestaJpa r where r.id = :id", UUID.class)
                .setParameter("id", id).getResultList().isEmpty();
    }

    @Override
    public Optional<RichiestaDiMisura> cercaPerAggiornamento(UUID id) {
        return LetturaConLock.blocca(entityManager, RichiestaJpa.class, id, LockModeType.PESSIMISTIC_WRITE)
                .map(RichiestaJpa::aDominio);
    }

    @Override
    public boolean aggiorna(StatoRichiesta statoAtteso, RichiestaDiMisura richiesta, OrigineTransizione origine) {
        var entita = entityManager.find(RichiestaJpa.class, richiesta.id());
        if (entita == null || !entityManager.getLockMode(entita).equals(LockModeType.PESSIMISTIC_WRITE)) {
            throw new IllegalStateException("Aggiornamento senza lock della richiesta");
        }
        // Sotto lock l'entità riflette la riga bloccata e le modifiche della transazione: una
        // transizione già salvata o calcolata da una lettura precedente al lock non passa.
        if (entita.getStato() != statoAtteso) {
            return false;
        }
        if (richiesta.stato() == statoAtteso) {
            throw new IllegalArgumentException("La transizione non cambia lo stato della pratica");
        }
        entita.aggiorna(richiesta, origine.avvenutaIl());
        registraTransizione(richiesta.id(), statoAtteso, richiesta.stato(), origine);
        return true;
    }

    @Override
    public Optional<OrigineTransizione> origineIngresso(UUID richiestaId, StatoRichiesta stato) {
        return entityManager.createQuery("""
                select t from TransizioneRichiestaJpa t where t.richiestaId = :richiesta and t.statoA = :stato
                order by t.avvenutaIl desc, t.id desc
                """, TransizioneRichiestaJpa.class)
                .setParameter("richiesta", richiestaId)
                .setParameter("stato", stato)
                .setMaxResults(1)
                .getResultStream().findFirst().map(TransizioneRichiestaJpa::origine);
    }

    /** Aggiunge allo storico il cambio di stato, che si salva con la transazione chiamante. */
    private void registraTransizione(UUID richiestaId, StatoRichiesta da, StatoRichiesta a,
            OrigineTransizione origine) {
        entityManager.persist(new TransizioneRichiestaJpa(richiestaId, da, a, origine));
    }

    /**
     * Una sola lettura delle pratiche, senza join con proposte, sedi o comuni. Il passaggio alla conferma
     * sposta la pratica tra i due conteggi anche se un altro utente la modifica durante la lettura.
     */
    @Override
    public Map<UUID, CaricoErogatore> carichi(Instant da) {
        // PostgreSQL salva microsecondi. Arrotondare per difetto conterebbe un inizio già superato.
        int resto = da.getNano() % 1_000;
        Instant soglia = resto == 0 ? da : da.plusNanos(1_000 - resto);
        var righe = entityManager.createQuery("""
                select r.erogatoreId, count(r) filter (where r.stato in :stati),
                       count(r) filter (where r.stato in :programmazione),
                       min(r.accordo.dataOra) filter (where r.stato in :stati)
                from RichiestaJpa r
                where r.erogatoreId is not null and (r.stato in :programmazione
                    or (r.stato in :stati and r.accordo.dataOra >= :da))
                group by r.erogatoreId
                """, Object[].class)
                .setParameter("stati", CON_APPUNTAMENTO)
                .setParameter("programmazione", IN_TRATTATIVA)
                .setParameter("da", soglia).getResultList();
        Map<UUID, CaricoErogatore> risultato = new HashMap<>();
        righe.forEach(r -> risultato.put((UUID) r[0], new CaricoErogatore(
                Math.toIntExact((Long) r[1]), Math.toIntExact((Long) r[2]), (Instant) r[3])));
        return Map.copyOf(risultato);
    }

    @Override
    public Optional<RichiestaDiMisura> cercaPerInvio(UUID titolareId, UUID riferimentoInvio) {
        if (riferimentoInvio == null) {
            return Optional.empty();
        }
        return entityManager.createQuery("""
                select r from RichiestaJpa r
                where r.titolareId = :titolare and r.riferimentoInvio = :riferimento
                """, RichiestaJpa.class)
                .setParameter("titolare", titolareId).setParameter("riferimento", riferimentoInvio)
                .getResultStream().findFirst().map(RichiestaJpa::aDominio);
    }

    @Override
    public List<RichiestaDiMisura> cercaPerTitolare(UUID titolareId, FiltroRichieste filtro, Paginazione pagina) {
        return leggi(Condizioni.perTitolare(titolareId, filtro), filtro, pagina);
    }

    @Override
    public long contaPerTitolare(UUID titolareId, FiltroRichieste filtro) {
        return conta(Condizioni.perTitolare(titolareId, filtro));
    }

    @Override
    public List<RichiestaDiMisura> codaBanco(FiltroRichieste filtro, Paginazione pagina) {
        return leggi(Condizioni.codaBanco(filtro), filtro, pagina);
    }

    @Override
    public long contaCodaBanco(FiltroRichieste filtro) {
        return conta(Condizioni.codaBanco(filtro));
    }

    @Override
    public Map<StatoRichiesta, Long> contaCodaPerStato() {
        Map<StatoRichiesta, Long> conteggi = new EnumMap<>(StatoRichiesta.class);
        CODA_BANCO.forEach(stato -> conteggi.put(stato, 0L));
        entityManager.createQuery("""
                select r.stato, count(r) from RichiestaJpa r where r.stato in :stati group by r.stato
                """, Object[].class)
                .setParameter("stati", CODA_BANCO)
                .getResultList()
                .forEach(riga -> conteggi.put((StatoRichiesta) riga[0], (Long) riga[1]));
        return Collections.unmodifiableMap(conteggi);
    }

    @Override
    public void registraAperturaCoda(UUID accountId, Instant istante) {
        // Due schede aperte insieme non sbagliano il contatore: vince l'apertura più recente.
        entityManager.createNativeQuery("""
                insert into richieste_aperture_coda (account_id, aperta_il) values (:account, :istante)
                on conflict (account_id) do update
                    set aperta_il = greatest(richieste_aperture_coda.aperta_il, excluded.aperta_il)
                """)
                .setParameter("account", accountId)
                .setParameter("istante", istante)
                .executeUpdate();
    }

    @Override
    public long contaArriviDopoAperturaCoda(UUID accountId) {
        return ((Number) entityManager.createNativeQuery("""
                select count(*) from richieste r
                 where r.stato in (:stati)
                   and r.inviata_il > coalesce((select a.aperta_il from richieste_aperture_coda a
                                                 where a.account_id = :account), '-infinity')
                """)
                .setParameter("stati", DA_PRENDERE_IN_CARICO)
                .setParameter("account", accountId)
                .getSingleResult()).longValue();
    }

    @Override
    public List<EsitoArchiviato> archivioEsiti(FiltroArchivio filtro, Paginazione pagina) {
        // Stesso ordine dell'indice dell'archivio, letto in un verso o nell'altro: senza data in fondo ai recenti.
        String ordine = filtro.ricerca().piuRecentiPrima()
                ? " order by r.esitoIl desc nulls last, r.id desc"
                : " order by r.esitoIl asc nulls first, r.id asc";
        Condizioni condizioni = Condizioni.archivio(filtro);
        return condizioni.parametri(entityManager.createQuery(QueryHql.componi("select r from RichiestaJpa r where ",
                        condizioni.clausola(), ordine), RichiestaJpa.class))
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList().stream().map(r -> new EsitoArchiviato(r.aDominio(), r.getEsitoIl())).toList();
    }

    @Override
    public Map<StatoRichiesta, Long> contaArchivioPerEsito(FiltroArchivio filtro) {
        Map<StatoRichiesta, Long> conteggi = new EnumMap<>(StatoRichiesta.class);
        ESITI.forEach(stato -> conteggi.put(stato, 0L));
        Condizioni condizioni = Condizioni.archivio(filtro);
        condizioni.parametri(entityManager.createQuery(QueryHql.componi(
                        "select r.stato, count(r) from RichiestaJpa r where ", condizioni.clausola(), " group by r.stato"),
                        Object[].class))
                .getResultList()
                .forEach(riga -> conteggi.put((StatoRichiesta) riga[0], (Long) riga[1]));
        return Collections.unmodifiableMap(conteggi);
    }

    @Override
    public List<RichiestaDiMisura> confermateConAppuntamento(UUID accountId, Instant dal, Instant al) {
        // L'erogatore usa l'indice del carico (erogatore, stato, data dell'accordo); la titolare quello degli invii.
        return entityManager.createQuery("""
                select r from RichiestaJpa r
                where r.stato in :stati
                  and (r.erogatoreId = :account or r.titolareId = :account)
                  and r.accordo.dataOra >= :dal and r.accordo.dataOra < :al
                order by r.accordo.dataOra, r.id
                """, RichiestaJpa.class)
                .setParameter("stati", CON_APPUNTAMENTO)
                .setParameter("account", accountId)
                .setParameter("dal", dal)
                .setParameter("al", al)
                .getResultList().stream().map(RichiestaJpa::aDominio).toList();
    }

    /** Una pagina in ordine di invio, con l'identificativo come spareggio: l'ordine è lo stesso a ogni lettura. */
    private List<RichiestaDiMisura> leggi(Condizioni condizioni, FiltroRichieste filtro, Paginazione pagina) {
        String verso = filtro.piuRecentiPrima() ? " desc" : "";
        return condizioni.parametri(entityManager.createQuery(QueryHql.componi("select r from RichiestaJpa r where ",
                        condizioni.clausola(), " order by r.inviataIl", verso, ", r.id", verso), RichiestaJpa.class))
                .setFirstResult(pagina.primo())
                .setMaxResults(pagina.dimensione())
                .getResultList().stream().map(RichiestaJpa::aDominio).toList();
    }

    private long conta(Condizioni condizioni) {
        return condizioni.parametri(entityManager.createQuery(
                QueryHql.componi("select count(r) from RichiestaJpa r where ", condizioni.clausola()), Long.class))
                .getSingleResult();
    }

    /**
     * Condizioni di un elenco: il perimetro (titolare o coda) più stato e parole cercate. Ogni parola diventa un
     * elenco di misure, OPT, comuni e stati corrispondenti, quindi la ricerca usa gli stessi indici dell'elenco senza
     * filtro.
     */
    private static final class Condizioni {
        private final StringBuilder clausola;
        private final Map<String, Object> valori = new HashMap<>();

        private Condizioni(String perimetro, String nome, Object valore, FiltroRichieste filtro) {
            clausola = new StringBuilder(perimetro);
            valori.put(nome, valore);
            if (filtro.stato() != null) {
                clausola.append(" and r.stato = :stato");
                valori.put("stato", filtro.stato());
            }
            for (int indice = 0; indice < filtro.parole().size(); indice++) {
                var corrispondenze = filtro.parole().get(indice);
                List<String> alternative = new ArrayList<>();
                aggiungi(alternative, "r.misuraId in :misure" + indice, "misure" + indice, corrispondenze.misure());
                aggiungi(alternative, "r.titolareId in :titolari" + indice, "titolari" + indice,
                        corrispondenze.titolari());
                aggiungi(alternative, "r.comuneCodice in :comuni" + indice, "comuni" + indice,
                        corrispondenze.comuni());
                aggiungi(alternative, "r.stato in :statiCercati" + indice, "statiCercati" + indice,
                        corrispondenze.stati());
                clausola.append(alternative.isEmpty() ? " and 1 = 0" : " and (" + String.join(" or ", alternative) + ")");
            }
        }

        static Condizioni perTitolare(UUID titolareId, FiltroRichieste filtro) {
            return new Condizioni("r.titolareId = :titolare", "titolare", titolareId, filtro);
        }

        static Condizioni codaBanco(FiltroRichieste filtro) {
            return new Condizioni("r.stato in :stati", "stati", CODA_BANCO, filtro);
        }

        /** Archivio degli esiti: periodo dell'esito e dati scaduti si aggiungono a esito e parole. */
        static Condizioni archivio(FiltroArchivio filtro) {
            var condizioni = new Condizioni("r.stato in :stati", "stati", ESITI, filtro.ricerca());
            condizioni.aggiungiSePresente(" and r.esitoIl >= :dal", "dal", filtro.dal());
            condizioni.aggiungiSePresente(" and r.esitoIl < :al", "al", filtro.al());
            condizioni.escludiDatiScaduti(filtro.datiScaduti());
            return condizioni;
        }

        String clausola() {
            return clausola.toString();
        }

        <T> TypedQuery<T> parametri(TypedQuery<T> query) {
            valori.forEach(query::setParameter);
            return query;
        }

        private void aggiungiSePresente(String condizione, String nome, Object valore) {
            if (valore != null) {
                clausola.append(condizione);
                valori.put(nome, valore);
            }
        }

        /**
         * Una condizione per OPT: le OPT con i dati scaduti sono poche, quelle revocate da oltre il periodo di
         * conservazione, e il confronto con la data d'invio lascia visibili le richieste inviate dopo una riattivazione.
         */
        private void escludiDatiScaduti(Map<UUID, Instant> datiScaduti) {
            int indice = 0;
            for (var scadenza : datiScaduti.entrySet()) {
                clausola.append(" and not (r.titolareId = :scaduto").append(indice)
                        .append(" and r.inviataIl <= :scadutoFino").append(indice).append(')');
                valori.put("scaduto" + indice, scadenza.getKey());
                valori.put("scadutoFino" + indice, scadenza.getValue());
                indice++;
            }
        }

        private void aggiungi(List<String> alternative, String condizione, String nome, Set<?> ammessi) {
            if (!ammessi.isEmpty()) {
                alternative.add(condizione);
                valori.put(nome, ammessi);
            }
        }
    }
}
