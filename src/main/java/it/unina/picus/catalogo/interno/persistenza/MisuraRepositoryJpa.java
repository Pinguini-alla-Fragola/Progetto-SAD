package it.unina.picus.catalogo.interno.persistenza;

import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.shared.LetturaConLock;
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
 * {@link MisuraJpa} mantenendo lock pessimistici in aggiornamento e segnalando un codice già usato
 * tramite risultato vuoto.</p>
 *
 * <p>Un codice già usato è un esito previsto, non un guasto: la creazione lo lascia all'indice univoco con
 * {@code on conflict do nothing} e la modifica lo controlla prima di scrivere, così PostgreSQL e Hibernate non
 * registrano nei log errori di violazione per un conflitto gestito (#211). Un conflitto su un altro vincolo,
 * come la chiave primaria, non diventa un codice duplicato: interrompe la creazione con un errore. La
 * violazione resta intercettata per due modifiche concorrenti verso lo stesso codice.</p>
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
        return LetturaConLock.blocca(entityManager, MisuraJpa.class, misuraId, LockModeType.PESSIMISTIC_WRITE)
                .map(MisuraJpa::aDominio);
    }

    @Override
    public Optional<MisuraDiCatalogo> bloccaInLettura(long misuraId) {
        return LetturaConLock.blocca(entityManager, MisuraJpa.class, misuraId, LockModeType.PESSIMISTIC_READ)
                .map(MisuraJpa::aDominio);
    }

    @Override
    public Optional<MisuraDiCatalogo> salvaNuova(MisuraDiCatalogo misura) {
        Objects.requireNonNull(misura, "misura");
        if (misura.id() != null) {
            throw new IllegalArgumentException("Una nuova misura non deve avere un identificativo preesistente");
        }
        // Con un'altra creazione dello stesso codice in corso l'inserimento aspetta il suo esito sull'indice:
        // se è confermata non inserisce nulla, se è annullata inserisce. Il conflitto resta senza bersaglio
        // perché il codice ha due indici univoci (esatto e lower) e una clausola ne può nominare uno solo:
        // in una gara tra codici identici quello non nominato solleverebbe la violazione.
        int inserite = entityManager.createNativeQuery("""
                        insert into catalogo_misure (codice, nome, descrizione, erogabile_a_distanza, attiva)
                        values (:codice, :nome, :descrizione, :erogabileADistanza, :attiva)
                        on conflict do nothing
                        """)
                .setParameter("codice", misura.codice())
                .setParameter("nome", misura.nome())
                .setParameter("descrizione", misura.descrizione())
                .setParameter("erogabileADistanza", misura.erogabileADistanza())
                .setParameter("attiva", misura.attiva())
                .executeUpdate();
        if (inserite == 0) {
            // Dopo l'attesa sull'indice questa istruzione vede la misura confermata dall'altra transazione: se il
            // codice è libero il conflitto riguarda un altro vincolo, per esempio la chiave primaria con la
            // sequenza rimasta indietro, ed è un guasto da segnalare.
            if (codiceGiaUsato(misura.codice())) {
                return Optional.empty();
            }
            throw new DataIntegrityViolationException("Inserimento della misura " + misura.codice()
                    + " rifiutato da un vincolo diverso dal codice, per esempio la chiave primaria");
        }
        MisuraJpa entita = entityManager.createQuery("select m from MisuraJpa m where m.codice = :codice",
                        MisuraJpa.class)
                .setParameter("codice", misura.codice())
                .getSingleResult();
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
        // Prima di cambiare l'entità: la consultazione scriverebbe la modifica in anticipo.
        if (codiceUsatoDaAltre(misura)) {
            return Optional.empty();
        }
        entita.aggiorna(misura);
        if (!eseguiConControlloUnicita(entityManager::flush)) {
            return Optional.empty();
        }
        return Optional.of(staccaEConverti(entita));
    }

    private boolean codiceGiaUsato(String codice) {
        return entityManager.createQuery("select count(m) from MisuraJpa m where lower(m.codice) = lower(:codice)",
                        Long.class)
                .setParameter("codice", codice)
                .getSingleResult() > 0;
    }

    private boolean codiceUsatoDaAltre(MisuraDiCatalogo misura) {
        return entityManager.createQuery("""
                        select count(m) from MisuraJpa m where lower(m.codice) = lower(:codice) and m.id <> :id
                        """, Long.class)
                .setParameter("codice", misura.codice())
                .setParameter("id", misura.id())
                .getSingleResult() > 0;
    }

    private MisuraDiCatalogo staccaEConverti(MisuraJpa entita) {
        MisuraDiCatalogo salvata = entita.aDominio();
        // Rimuove l'istanza gestita dalla cache L1 così un successivo caricamento in lock
        // nella stessa transazione acquisisce sempre esplicitamente PESSIMISTIC_WRITE.
        entityManager.detach(entita);
        return salvata;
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
