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

    /** Stabilizza la configurazione TM-OPT-01 mentre la transazione registra i conteggi. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = " + ConfigurazioneMonitoraggioJpa.ID_UNICO)
    Optional<ConfigurazioneMonitoraggioJpa> bloccaPerRegistrazione();

    /**
     * Blocca la riga in modo esclusivo per una pubblicazione o una modifica delle regole: attende gli invii
     * pendenti, impedisce nuovi invii fino al termine e serializza le scritture concorrenti.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = " + ConfigurazioneMonitoraggioJpa.ID_UNICO)
    Optional<ConfigurazioneMonitoraggioJpa> bloccaInScrittura();
}