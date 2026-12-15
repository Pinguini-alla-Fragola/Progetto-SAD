package it.unina.picus.utenze.interno.persistenza;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.jpa.repository.JpaRepository;

import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

public interface ProfiloOperatoreRepository extends JpaRepository<ProfiloOperatoreJpa, UUID> {
    boolean existsByCodiceFiscale(String codiceFiscale);

    @Query("""
            select p.accountId as accountId, a.nome as nome, p.tipologia as tipologia,
                   p.comuneCodice as comuneCodice, p.centroPicus as centroPicus
            from ProfiloOperatoreJpa p, OperatoreMisuraJpa m, AccountJpa a
            where p.accountId = m.id.accountId and p.accountId = a.id and m.id.misuraId = :misura
              and a.stato = ATTIVO and a.ruolo = OPERATORE
            """)
    List<ProfiloCompatibile> perMisura(@Param("misura") long misuraId);

    @Query("""
            select p.accountId as accountId, a.nome as nome, p.tipologia as tipologia,
                   p.comuneCodice as comuneCodice, p.centroPicus as centroPicus
            from ProfiloOperatoreJpa p, OperatoreMisuraJpa m, AccountJpa a
            where p.accountId = m.id.accountId and p.accountId = a.id and m.id.misuraId = :misura
              and a.stato = ATTIVO and a.ruolo = OPERATORE
              and (p.comuneCodice in :comuni
                   or exists (select 1 from OperatoreComuneJpa c
                              where c.id.accountId = p.accountId and c.id.comuneCodice in :comuni)
                   or (:centri = true and p.centroPicus = true))
            """)
    List<ProfiloCompatibile> perMisuraNeiComuni(@Param("misura") long misuraId,
            @Param("comuni") Set<String> comuni, @Param("centri") boolean includiCentriPicus);

    /** Dati per l'intero CSV del Banco: solo quelli inseriti alla creazione, mai sede, consensi o accessi. */
    @Query(SELEZIONE_ANAGRAFICA + "where a.ruolo = OPERATORE and a.stato in (ATTIVO, IN_ATTESA_DI_ATTIVAZIONE)")
    List<RigaAnagrafica> anagraficheEsportabili();

    @Query(SELEZIONE_ANAGRAFICA + "where p.codiceFiscale = :codiceFiscale")
    Optional<RigaAnagrafica> anagraficaPerCodiceFiscale(@Param("codiceFiscale") String codiceFiscale);

    /** L'email dell'account è unica senza distinguere maiuscole (V43): il confronto usa lo stesso indice. */
    @Query(SELEZIONE_ANAGRAFICA + "where lower(a.email) = lower(:email)")
    Optional<RigaAnagrafica> anagraficaPerEmail(@Param("email") String email);

    String SELEZIONE_ANAGRAFICA = """
            select p.accountId, p.nome, p.cognome, a.nome, p.codiceFiscale, a.email, p.telefono, p.tipologia,
                   p.comuneCodice, p.centroPicus, a.stato
            from ProfiloOperatoreJpa p join AccountJpa a on a.id = p.accountId
            """;

    /** Profilo e account di un operatore; nome e cognome mancano solo negli operatori creati prima dei campi separati. */
    record RigaAnagrafica(UUID accountId, String nome, String cognome, String nomeAccount, String codiceFiscale,
            String email, String telefono, TipoErogatore tipologia, String comuneCodice, boolean centroPicus,
            StatoUtenza stato) {}

    interface ProfiloCompatibile {
        UUID getAccountId();
        String getNome();
        TipoErogatore getTipologia();
        String getComuneCodice();
        boolean isCentroPicus();
    }
}
