package it.unina.picus.monitoraggio.interno.persistenza;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;

/** Righe delle regole delle rettifiche, una per tipo di scheda; l'assenza di una riga è un errore tecnico. */
interface FinestraRettificaRepository extends JpaRepository<FinestraRettificaJpa, TipoScheda> {

    /**
     * Blocca in lettura le regole mentre una rettifica si salva: un cambio di regole concorrente attende il commit, e
     * una rettifica che arriva dopo il cambio legge le regole nuove.
     *
     * @param tipo tipo di scheda rettificata
     * @return le regole del tipo
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select f from FinestraRettificaJpa f where f.tipo = :tipo")
    Optional<FinestraRettificaJpa> bloccaPerRettifica(TipoScheda tipo);

    /**
     * Blocca le regole in modo esclusivo per modificarle: attende le rettifiche in corso e serializza i salvataggi
     * concorrenti del Banco.
     *
     * @param tipo tipo di scheda delle regole
     * @return le regole del tipo
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FinestraRettificaJpa f where f.tipo = :tipo")
    Optional<FinestraRettificaJpa> bloccaInScrittura(TipoScheda tipo);
}
