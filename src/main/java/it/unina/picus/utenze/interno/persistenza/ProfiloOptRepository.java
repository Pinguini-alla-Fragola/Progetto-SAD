package it.unina.picus.utenze.interno.persistenza;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

import it.unina.picus.utenze.interno.applicazione.ArchivioAnagraficaOpt.AnagraficaCsv;

public interface ProfiloOptRepository extends JpaRepository<ProfiloOptJpa, UUID> {

    boolean existsByCodiceStrutturaIgnoreCase(String codiceStruttura);

    /** Dati correnti per l'intero CSV del Banco, senza filtri della pagina né dati della sede. */
    @Query("""
            select p.codiceStruttura, a.nome, p.comuneCodice, a.email
            from ProfiloOptJpa p join AccountJpa a on a.id = p.accountId
            where a.ruolo = OPT and a.stato in (ATTIVO, IN_ATTESA_DI_ATTIVAZIONE)
            order by p.codiceStruttura
            """)
    List<AnagraficaCsv> anagraficheEsportabili();

    /**
     * Identifica l'utenza OPT tramite il codice struttura, indipendentemente dallo stato.
     *
     * @param codiceStruttura codice struttura normalizzato in maiuscolo
     * @return identificativo dell'utenza, se registrata
     */
    @Query("select p.accountId from ProfiloOptJpa p where upper(p.codiceStruttura) = :codiceStruttura")
    Optional<UUID> cercaAccountPerCodiceStruttura(@Param("codiceStruttura") String codiceStruttura);

    @Query("""
            select p.accountId as accountId, a.nome as nome, p.comuneCodice as comuneCodice
            from ProfiloOptJpa p, AccountJpa a
            where p.accountId = a.id and a.id in :ids and p.comuneCodice in :comuni
              and a.stato = ATTIVO and a.ruolo = OPT
            """)
    List<ProfiloAttivo> attiveNeiComuni(@Param("ids") Set<UUID> ids, @Param("comuni") Set<String> comuni);

    /**
     * Sedi delle OPT attive indicate, in una sola lettura e senza i byte delle foto.
     *
     * @param ids OPT da collocare sulla mappa
     * @return una voce per ogni OPT attiva tra quelle indicate
     */
    @Query("""
            select p.accountId as accountId, p.sedeIndirizzo as indirizzo, p.sedeLatitudine as latitudine,
                   p.sedeLongitudine as longitudine, p.fotoVersione as fotoVersione
            from ProfiloOptJpa p, AccountJpa a
            where p.accountId = a.id and a.id in :ids and a.stato = ATTIVO and a.ruolo = OPT
            """)
    List<SedeAttiva> sediAttive(@Param("ids") Set<UUID> ids);

    interface SedeAttiva {
        UUID getAccountId();
        String getIndirizzo();
        Double getLatitudine();
        Double getLongitudine();
        Long getFotoVersione();
    }

    interface ProfiloAttivo {
        UUID getAccountId();
        String getNome();
        String getComuneCodice();
    }
}
