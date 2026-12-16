package it.unina.picus.richieste.interno.persistenza;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Accede ai contatti di disponibilità tramite il pattern <em>Repository</em>, implementato con Spring Data JPA.
 *
 * <p>Raccoglie le query per consultare i contatti, ricostruire lo storico e leggere i riferimenti
 * necessari prima dell'aggiornamento.
 */
interface ContattoDisponibilitaRepository extends JpaRepository<ContattoDisponibilitaJpa, UUID> {

    /**
     * Identificativi dei contatti indirizzati all'erogatore con l'esito indicato.
     *
     * @param erogatoreId account destinatario
     * @param esito esito cercato
     * @return identificativi dei contatti
     */
    @Query("select c.id from ContattoDisponibilitaJpa c where c.erogatoreId = :erogatore and c.esito = :esito")
    List<UUID> idPerErogatoreEdEsito(@Param("erogatore") UUID erogatoreId, @Param("esito") String esito);

    /** Ordine persistente dei tentativi, anche quando due invii hanno lo stesso istante. */
    List<ContattoDisponibilitaJpa> findAllByRichiesta_IdOrderByOrdineInvioAsc(UUID richiestaId);

    /**
     * Cerca un contatto caricando anche la richiesta necessaria per il dettaglio.
     *
     * @param id identificativo del contatto
     * @return il contatto con la richiesta, oppure un valore vuoto se non esiste
     */
    @EntityGraph(attributePaths = "richiesta")
    Optional<ContattoDisponibilitaJpa> findOneById(UUID id);

    /** La pratica può avere un solo contatto in attesa. Gli interpelli passati non danno accesso. */
    @EntityGraph(attributePaths = "richiesta")
    Optional<ContattoDisponibilitaJpa> findByRichiesta_IdAndErogatoreIdAndEsito(
            UUID richiestaId, UUID erogatoreId, String esito);

    /**
     * Carica più contatti insieme alle rispettive richieste in una sola query.
     *
     * @param ids identificativi dei contatti
     * @return i contatti trovati con la richiesta già caricata
     */
    @EntityGraph(attributePaths = "richiesta")
    List<ContattoDisponibilitaJpa> findAllByIdIn(Collection<UUID> ids);

    /**
     * Legge i riferimenti necessari per verificare il destinatario e bloccare la richiesta.
     *
     * <p>La proiezione lascia il contatto fuori dal contesto di persistenza. Il servizio può quindi
     * leggere il suo esito dal database dopo aver acquisito il lock.
     *
     * @param id identificativo del contatto
     * @return identificativi della richiesta e del destinatario, oppure un valore vuoto
     */
    @Query("""
            select c.richiesta.id as richiestaId, c.erogatoreId as erogatoreId
            from ContattoDisponibilitaJpa c
            where c.id = :id
            """)
    Optional<RiferimentoContatto> cercaRiferimento(@Param("id") UUID id);

    /** Proiezione degli identificativi usati prima di acquisire il lock. */
    interface RiferimentoContatto {
        /** {@return identificativo della richiesta associata} */
        UUID getRichiestaId();

        /** {@return identificativo dell'account destinatario} */
        UUID getErogatoreId();
    }

    /** Carica solo la pagina richiesta con i dati della pratica, anche per i contatti chiusi. */
    @EntityGraph(attributePaths = "richiesta")
    Page<ContattoDisponibilitaJpa> findByErogatoreId(UUID erogatore, Pageable pagina);

    /** Filtra per esito e stato della pratica prima di contare e paginare. */
    @EntityGraph(attributePaths = "richiesta")
    Page<ContattoDisponibilitaJpa> findByErogatoreIdAndEsitoAndRichiesta_StatoIn(UUID erogatore, String esito,
            Collection<StatoRichiesta> stati, Pageable pagina);
}
