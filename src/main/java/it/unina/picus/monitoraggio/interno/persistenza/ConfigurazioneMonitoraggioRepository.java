package it.unina.picus.monitoraggio.interno.persistenza;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * Accesso all'unica riga di configurazione del monitoraggio, inserita da V24. La sua assenza è un
 * errore tecnico, segnalato allo stesso modo da ogni metodo.
 */
public interface ConfigurazioneMonitoraggioRepository extends JpaRepository<ConfigurazioneMonitoraggioJpa, Short> {

    /** {@return la riga unica di configurazione} */
    default ConfigurazioneMonitoraggioJpa unica() {
        return findById(ConfigurazioneMonitoraggioJpa.ID_UNICO)
                .orElseThrow(ConfigurazioneMonitoraggioRepository::assente);
    }

    /** {@return l'errore tecnico per la riga unica mancante} */
    static IllegalStateException assente() {
        return new IllegalStateException("Configurazione del monitoraggio assente.");
    }

    /**
     * Blocca in lettura le regole mentre una rettifica si salva: un cambio di regole concorrente attende il commit, e
     * una rettifica che arriva dopo il cambio legge le regole nuove.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = " + ConfigurazioneMonitoraggioJpa.ID_UNICO)
    Optional<ConfigurazioneMonitoraggioJpa> bloccaPerRettifica();

    /**
     * Blocca la riga in modo esclusivo per modificare le regole: attende le rettifiche in corso e serializza i
     * salvataggi concorrenti del Banco.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = " + ConfigurazioneMonitoraggioJpa.ID_UNICO)
    Optional<ConfigurazioneMonitoraggioJpa> bloccaInScrittura();
}