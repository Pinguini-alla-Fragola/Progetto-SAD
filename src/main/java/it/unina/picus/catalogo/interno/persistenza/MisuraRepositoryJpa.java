package it.unina.picus.catalogo.interno.persistenza;

import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Adattatore JPA/PostgreSQL della porta {@link MisuraRepository}.
 *
 * <p>Applica il pattern GoF <em>Adapter</em> per tradurre le operazioni del dominio su
 * {@link MisuraJpa} mantenendo lock pessimistici in aggiornamento e segnalando le violazioni
 * concorrenti di unicità del database tramite risultato vuoto.</p>
 */
@Repository
public class MisuraRepositoryJpa implements MisuraRepository {

    private static final String SQLSTATE_UNICO_VIOLATO = "23505";

    private final EntityManager entityManager;

    /**
     * Costruisce il repository con il gestore della persistenza JPA.
     *
     * @param entityManager contesto di persistenza iniettato da Spring
     */
    public MisuraRepositoryJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public String prossimoCodice() {
        bloccaGenerazioneCodici();
        String progressivo = (String) entityManager.createNativeQuery("""
                select cast(coalesce(max(cast(substring(codice from 2) as numeric)), 0) + 1 as text)
                from catalogo_misure where upper(codice) ~ '^M[0-9]+$'
                """).getSingleResult();
        return progressivo.length() == 1 ? "M0" + progressivo : "M" + progressivo;
    }

    @Override
    public List<MisuraDiCatalogo> trovaTutte() {
        return entityManager.createQuery(
                        "select m from MisuraJpa m order by m.codice, m.id", MisuraJpa.class)
                .getResultList()
                .stream()
                .map(MisuraJpa::aDominio)
                .toList();
    }

    @Override
    public Optional<MisuraDiCatalogo> cercaPerAggiornamento(long misuraId) {
        if (misuraId <= 0) {
            return Optional.empty();
        }
        MisuraJpa entita = entityManager.find(MisuraJpa.class, misuraId, LockModeType.PESSIMISTIC_WRITE);
        if (entita == null) {
            return Optional.empty();
        }
        // Se l'entità era già gestita, il lock non ricarica necessariamente i suoi attributi.
        entityManager.refresh(entita, LockModeType.PESSIMISTIC_WRITE);
        return Optional.of(entita.aDominio());
    }

    @Override
    public boolean esisteCodice(String codice) {
        return esisteCodiceEscludendo(codice, null);
    }

    @Override
    public boolean esisteCodiceSuAltraMisura(String codice, long misuraIdEsclusa) {
        return esisteCodiceEscludendo(codice, misuraIdEsclusa);
    }

    @Override
    public Optional<MisuraDiCatalogo> salvaNuova(MisuraDiCatalogo misura) {
        Objects.requireNonNull(misura, "misura");
        if (misura.id() != null) {
            throw new IllegalArgumentException("Una nuova misura non deve avere un identificativo preesistente");
        }
        bloccaGenerazioneCodici();
        MisuraJpa entita = MisuraJpa.nuova(misura);
        if (!eseguiConControlloUnicita(() -> {
            entityManager.persist(entita);
            entityManager.flush();
        })) {
            return Optional.empty();
        }
        return Optional.of(staccaEConverti(entita));
    }

    @Override
    public Optional<MisuraDiCatalogo> aggiorna(MisuraDiCatalogo misura) {
        Objects.requireNonNull(misura, "misura");
        if (misura.id() == null) {
            throw new IllegalArgumentException("L'aggiornamento richiede una misura già persistita");
        }
        MisuraJpa entita = entityManager.find(MisuraJpa.class, misura.id());
        if (entita == null || !LockModeType.PESSIMISTIC_WRITE.equals(entityManager.getLockMode(entita))) {
            throw new IllegalStateException("Aggiornamento senza lock della misura");
        }
        bloccaGenerazioneCodici();
        entita.aggiorna(misura);
        if (!eseguiConControlloUnicita(entityManager::flush)) {
            return Optional.empty();
        }
        return Optional.of(staccaEConverti(entita));
    }

    private void bloccaGenerazioneCodici() {
        // Coordina l'assegnazione automatica con le scritture che accettano ancora un codice esplicito.
        entityManager.createNativeQuery("select 1 from pg_advisory_xact_lock(6722302901)").getSingleResult();
    }

    private MisuraDiCatalogo staccaEConverti(MisuraJpa entita) {
        MisuraDiCatalogo salvata = entita.aDominio();
        // Rimuove l'istanza gestita dalla cache L1 così un successivo caricamento in lock
        // nella stessa transazione acquisisce sempre esplicitamente PESSIMISTIC_WRITE.
        entityManager.detach(entita);
        return salvata;
    }

    private boolean esisteCodiceEscludendo(String codice, Long misuraIdEsclusa) {
        if (codice == null) {
            return false;
        }
        String jpql = misuraIdEsclusa == null
                ? "select m.id from MisuraJpa m where lower(m.codice) = lower(:codice)"
                : "select m.id from MisuraJpa m where lower(m.codice) = lower(:codice) and m.id <> :esclusa";
        var query = entityManager.createQuery(jpql, Long.class)
                .setParameter("codice", codice)
                .setMaxResults(1);
        if (misuraIdEsclusa != null) {
            query.setParameter("esclusa", misuraIdEsclusa);
        }
        return !query.getResultList().isEmpty();
    }

    private boolean eseguiConControlloUnicita(Runnable operazione) {
        try {
            operazione.run();
            return true;
        } catch (PersistenceException | DataIntegrityViolationException ex) {
            if (contieneViolazioneUnicita(ex)) {
                return false;
            }
            throw ex;
        }
    }

    private static boolean contieneViolazioneUnicita(Throwable errore) {
        for (Throwable causa = errore; causa != null; causa = causa.getCause()) {
            if (causa instanceof SQLException sql && SQLSTATE_UNICO_VIOLATO.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
