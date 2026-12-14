package it.unina.picus.richieste.interno.persistenza;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.PropostaAppuntamento;
import it.unina.picus.richieste.interno.dominio.ProposteRepository;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.richieste.interno.dominio.StatoPratica;
import jakarta.persistence.EntityManager;

/** Adattatore PostgreSQL/JPA delle proposte di appuntamento. */
@Repository
class ProposteRepositoryJpa implements ProposteRepository {
    private static final Set<StatoRichiesta> IN_TRATTATIVA = StatiPratica.codici(StatoPratica::consenteTrattativa);
    private final EntityManager entityManager;

    ProposteRepositoryJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public List<PropostaAppuntamento> elenco(UUID richiestaId) {
        return entityManager.createQuery("""
                select p from PropostaAppuntamentoJpa p where p.richiestaId = :richiesta order by p.numero
                """, PropostaAppuntamentoJpa.class)
                .setParameter("richiesta", richiestaId)
                .getResultList().stream().map(PropostaAppuntamentoJpa::aDominio).toList();
    }

    @Override
    public void sostituisciCorrente(PropostaAppuntamento nuova) {
        corrente(nuova.richiestaId()).forEach(corrente -> corrente.supera(nuova.propostaIl()));
        // Hibernate inserisce prima di aggiornare: senza questo flush la nuova proposta corrente arriverebbe prima
        // della sostituzione della vecchia e violerebbe l'indice della proposta corrente.
        entityManager.flush();
        entityManager.persist(new PropostaAppuntamentoJpa(nuova));
    }

    @Override
    public void registraAssenso(PropostaAppuntamento accettata) {
        corrente(accettata.richiestaId()).stream()
                .filter(corrente -> corrente.getNumero() == accettata.numero())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Assenso a una proposta che non è quella corrente"))
                .accetta(accettata.accettataDa(), accettata.accettataIl());
    }

    @Override
    public List<PropostaAppuntamento> correntiDellErogatore(UUID erogatoreId, Instant dal, Instant al) {
        // Le richieste dall'indice del carico (erogatore, stato), la proposta corrente dall'indice unico parziale.
        return entityManager.createQuery("""
                select p from PropostaAppuntamentoJpa p, RichiestaJpa r
                where r.id = p.richiestaId
                  and r.erogatoreId = :erogatore
                  and r.stato in :trattativa
                  and p.superataIl is null
                  and p.dataOra >= :dal and p.dataOra < :al
                order by p.dataOra, p.richiestaId
                """, PropostaAppuntamentoJpa.class)
                .setParameter("erogatore", erogatoreId)
                .setParameter("trattativa", IN_TRATTATIVA)
                .setParameter("dal", dal)
                .setParameter("al", al)
                .getResultList().stream().map(PropostaAppuntamentoJpa::aDominio).toList();
    }

    private List<PropostaAppuntamentoJpa> corrente(UUID richiestaId) {
        return entityManager.createQuery("""
                select p from PropostaAppuntamentoJpa p where p.richiestaId = :richiesta and p.superataIl is null
                """, PropostaAppuntamentoJpa.class)
                .setParameter("richiesta", richiestaId)
                .getResultList();
    }
}
