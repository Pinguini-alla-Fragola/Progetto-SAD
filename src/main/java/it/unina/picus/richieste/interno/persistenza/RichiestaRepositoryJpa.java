package it.unina.picus.richieste.interno.persistenza;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.ImprontaDescrizione;
import it.unina.picus.richieste.interno.dominio.OrigineTransizione;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.richieste.interno.dominio.StatoPratica;
import it.unina.picus.shared.LetturaConLock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.query.TypedParameterValue;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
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
public class RichiestaRepositoryJpa implements RichiestaRepository {
    private static final Set<StatoRichiesta> CODA_BANCO = StatiPratica.codici(StatoPratica::inCodaBanco);
    private static final Set<StatoRichiesta> ANNULLABILI_PER_REVOCA =
            StatiPratica.codici(StatoPratica::annullabilePerRevocaErogatore);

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
        entita.aggiorna(richiesta);
        registraTransizione(richiesta.id(), statoAtteso, richiesta.stato(), origine);
        return true;
    }

    @Override
    public Map<UUID, Instant> entrateNegliStati(Map<UUID, StatoRichiesta> statiLetti) {
        if (statiLetti.isEmpty()) {
            return Map.of();
        }
        // Lo stato viene da chi ha letto la pratica, non dalla riga attuale: una transizione
        // registrata nel frattempo non può dare a quello stato l'istante di un altro.
        var righe = entityManager.createQuery("""
                select t.richiestaId, t.statoA, max(t.avvenutaIl) from TransizioneRichiestaJpa t
                where t.richiestaId in :ids
                group by t.richiestaId, t.statoA
                """, Object[].class)
                .setParameter("ids", Set.copyOf(statiLetti.keySet()))
                .getResultList();
        Map<UUID, Instant> risultato = new HashMap<>();
        righe.stream().filter(r -> r[1] == statiLetti.get((UUID) r[0]))
                .forEach(r -> risultato.put((UUID) r[0], (Instant) r[2]));
        return Map.copyOf(risultato);
    }

    /** Aggiunge allo storico il cambio di stato, che si salva con la transazione chiamante. */
    private void registraTransizione(UUID richiestaId, StatoRichiesta da, StatoRichiesta a,
            OrigineTransizione origine) {
        entityManager.persist(new TransizioneRichiestaJpa(richiestaId, da, a, origine));
    }

    @Override
    public Map<UUID, Integer> carichiConfermati(Instant da) {
        var righe = entityManager.createQuery("""
                select r.erogatoreId, count(r) from RichiestaJpa r
                where r.stato = :stato and r.accordo.dataOra >= :da and r.erogatoreId is not null
                group by r.erogatoreId
                """, Object[].class)
                .setParameter("stato", StatoRichiesta.CONFERMATA).setParameter("da", da).getResultList();
        Map<UUID, Integer> risultato = new HashMap<>();
        righe.forEach(r -> risultato.put((UUID) r[0], Math.toIntExact((Long) r[1])));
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
    public List<RichiestaDiMisura> cercaPerTitolare(UUID titolareId) {
        return entityManager.createQuery("""
                select r from RichiestaJpa r where r.titolareId = :titolare order by r.inviataIl, r.id
                """, RichiestaJpa.class)
                .setParameter("titolare", titolareId)
                .getResultList().stream().map(RichiestaJpa::aDominio).toList();
    }

    @Override
    public List<RichiestaDiMisura> codaBanco() {
        return entityManager.createQuery("""
                select r from RichiestaJpa r where r.stato in :stati order by r.inviataIl, r.id
                """, RichiestaJpa.class)
                .setParameter("stati", CODA_BANCO)
                .getResultList().stream().map(RichiestaJpa::aDominio).toList();
    }
}
