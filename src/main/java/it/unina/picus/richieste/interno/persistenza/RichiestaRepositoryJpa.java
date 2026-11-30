package it.unina.picus.richieste.interno.persistenza;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.HashMap;

/** Adattatore PostgreSQL/JPA; il vincolo univoco coordina anche processi applicativi diversi. */
@Repository
public class RichiestaRepositoryJpa implements RichiestaRepository {
    private final EntityManager entityManager;

    public RichiestaRepositoryJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public RichiestaDiMisura registra(RichiestaDiMisura richiesta) {
        int inserite = entityManager.createNativeQuery("""
                insert into richieste
                    (id, titolare_id, misura_id, tipo_destinatario, comune_codice,
                     description, inviata_il, stato, riferimento_invio, persone_nucleo)
                values (:id, :titolare, :misura, :tipo, :comune, :descrizione, :inviata, :stato, :riferimento, cast(:persone as integer))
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
                .executeUpdate();
        if (inserite == 1) {
            return richiesta;
        }
        // READ COMMITTED: dopo il conflitto il secondo comando vede l'invio già committato.
        return cercaPerInvio(richiesta.titolareId(), richiesta.riferimentoInvio())
                .orElseThrow(() -> new IllegalStateException("Impossibile registrare l'invio"));
    }

    @Override
    public Optional<RichiestaDiMisura> cercaPerId(UUID id) {
        return Optional.ofNullable(entityManager.find(RichiestaJpa.class, id)).map(RichiestaJpa::aDominio);
    }

    @Override
    public boolean esiste(UUID id) {
        return !entityManager.createQuery("select r.id from RichiestaJpa r where r.id = :id", UUID.class)
                .setParameter("id", id).getResultList().isEmpty();
    }

    @Override
    public Optional<RichiestaDiMisura> cercaPerAggiornamento(UUID id) {
        var entita = entityManager.find(RichiestaJpa.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (entita == null) {
            return Optional.empty();
        }
        entityManager.refresh(entita, LockModeType.PESSIMISTIC_WRITE);
        return Optional.of(entita.aDominio());
    }

    @Override
    public void aggiorna(RichiestaDiMisura richiesta) {
        var entita = entityManager.find(RichiestaJpa.class, richiesta.id());
        if (entita == null || !entityManager.getLockMode(entita).equals(LockModeType.PESSIMISTIC_WRITE)) {
            throw new IllegalStateException("Aggiornamento senza lock della richiesta");
        }
        entita.aggiorna(richiesta);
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
    public List<RichiestaDiMisura> cercaPerErogatore(UUID erogatoreId) {
        return entityManager.createQuery("""
                select r from RichiestaJpa r where r.erogatoreId = :erogatore order by r.inviataIl, r.id
                """, RichiestaJpa.class)
                .setParameter("erogatore", erogatoreId)
                .getResultList().stream().map(RichiestaJpa::aDominio).toList();
    }

    @Override
    public void registraDataEsito(UUID richiestaId, Instant istante) {
        var entita = entityManager.find(RichiestaJpa.class, richiestaId);
        if (entita == null || !entityManager.getLockMode(entita).equals(LockModeType.PESSIMISTIC_WRITE)) {
            throw new IllegalStateException("Aggiornamento senza lock della richiesta");
        }
        entita.registraDataEsito(istante);
    }

    @Override
    public List<Long> misureInArchivio() {
        return entityManager.createQuery("""
                select distinct r.misuraId from RichiestaJpa r
                where r.stato in ('CONFERMATA', 'RIFIUTATA', 'ANNULLATA')
                """, Long.class).getResultList();
    }

    @Override
    public PaginaEsiti cercaEsiti(FiltroEsiti filtro, int offset, int limite) {
        StringBuilder condizioni = new StringBuilder(" from RichiestaJpa r where r.stato in :stati");
        Map<String, Object> valori = new LinkedHashMap<>();
        valori.put("stati", filtro.stati());
        if (filtro.da() != null) {
            condizioni.append(" and r.esitoRegistratoIl >= :da");
            valori.put("da", filtro.da());
        }
        if (filtro.primaDi() != null) {
            condizioni.append(" and r.esitoRegistratoIl < :primaDi");
            valori.put("primaDi", filtro.primaDi());
        }
        if (filtro.misure() != null) {
            if (filtro.misure().isEmpty() && filtro.organizzazioni().isEmpty()) {
                return new PaginaEsiti(List.of(), 0);
            }
            if (filtro.misure().isEmpty()) {
                condizioni.append(" and r.titolareId in :organizzazioni");
            } else if (filtro.organizzazioni().isEmpty()) {
                condizioni.append(" and r.misuraId in :misure");
            } else {
                condizioni.append(" and (r.misuraId in :misure or r.titolareId in :organizzazioni)");
            }
            if (!filtro.misure().isEmpty()) {
                valori.put("misure", filtro.misure());
            }
            if (!filtro.organizzazioni().isEmpty()) {
                valori.put("organizzazioni", filtro.organizzazioni());
            }
        }
        var conteggio = entityManager.createQuery("select count(r)" + condizioni, Long.class);
        var righe = entityManager.createQuery("select r" + condizioni
                + " order by r.esitoRegistratoIl desc nulls last, r.inviataIl desc, r.id", RichiestaJpa.class)
                .setFirstResult(offset).setMaxResults(limite);
        valori.forEach(conteggio::setParameter);
        valori.forEach(righe::setParameter);
        long totale = conteggio.getSingleResult();
        return new PaginaEsiti(righe.getResultList().stream()
                .map(r -> new Esito(r.aDominio(), r.dataEsito())).toList(), totale);
    }

    @Override
    public List<RichiestaDiMisura> codaBanco() {
        return entityManager.createQuery("""
                select r from RichiestaJpa r where r.stato in :stati order by r.inviataIl, r.id
                """, RichiestaJpa.class)
                .setParameter("stati", List.of(StatoRichiesta.CREATA, StatoRichiesta.PRESA_IN_CARICO,
                        StatoRichiesta.IN_PROGRAMMAZIONE))
                .getResultList().stream().map(RichiestaJpa::aDominio).toList();
    }
}
