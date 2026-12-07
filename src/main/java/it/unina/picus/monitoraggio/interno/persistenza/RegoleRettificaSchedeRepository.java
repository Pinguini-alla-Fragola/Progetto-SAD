package it.unina.picus.monitoraggio.interno.persistenza;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** Accesso all'unica riga delle regole sulle rettifiche delle schede; la sua assenza è un errore tecnico. */
public interface RegoleRettificaSchedeRepository extends JpaRepository<RegoleRettificaSchedeJpa, Short> {

    /** {@return la riga unica delle regole} */
    default RegoleRettificaSchedeJpa unica() {
        return findById(RegoleRettificaSchedeJpa.ID_UNICO).orElseThrow(RegoleRettificaSchedeRepository::assente);
    }

    /** {@return l'errore tecnico per la riga unica mancante} */
    static IllegalStateException assente() {
        return new IllegalStateException("Regole sulle rettifiche delle schede assenti.");
    }

    /**
     * Blocca in lettura le regole mentre una rettifica si salva: un cambio di regole concorrente attende il commit, e
     * una rettifica che arriva dopo il cambio legge le regole nuove.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select r from RegoleRettificaSchedeJpa r where r.id = " + RegoleRettificaSchedeJpa.ID_UNICO)
    Optional<RegoleRettificaSchedeJpa> bloccaPerRettifica();

    /** Blocca le regole in modo esclusivo per modificarle: serializza i salvataggi concorrenti del Banco. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RegoleRettificaSchedeJpa r where r.id = " + RegoleRettificaSchedeJpa.ID_UNICO)
    Optional<RegoleRettificaSchedeJpa> bloccaInScrittura();
}
