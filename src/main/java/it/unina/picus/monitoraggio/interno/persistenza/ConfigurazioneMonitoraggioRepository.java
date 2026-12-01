package it.unina.picus.monitoraggio.interno.persistenza;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ConfigurazioneMonitoraggioRepository extends JpaRepository<ConfigurazioneMonitoraggioJpa, Short> {

    /** Stabilizza la configurazione TM-OPT-01 mentre la transazione registra i conteggi. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = 1")
    Optional<ConfigurazioneMonitoraggioJpa> bloccaPerRegistrazione();

    /** Attende gli invii pendenti e impedisce nuovi invii fino al termine della pubblicazione. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = 1")
    Optional<ConfigurazioneMonitoraggioJpa> bloccaPerPubblicazione();
}