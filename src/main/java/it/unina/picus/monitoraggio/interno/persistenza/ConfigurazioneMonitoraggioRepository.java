package it.unina.picus.monitoraggio.interno.persistenza;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface ConfigurazioneMonitoraggioRepository extends JpaRepository<ConfigurazioneMonitoraggioJpa, Short> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = :id")
    Optional<ConfigurazioneMonitoraggioJpa> cercaPerAggiornamento(@Param("id") short id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from ConfigurazioneMonitoraggioJpa c where c.id = :id")
    Optional<ConfigurazioneMonitoraggioJpa> cercaPerRettifica(@Param("id") short id);
}