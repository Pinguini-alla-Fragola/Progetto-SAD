package it.unina.picus.agenti.interno.applicazione;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.utenze.api.RuoloUtente;

/** Conservazione delle impostazioni del Banco e dei collegamenti degli assistenti AI. */
public interface ArchivioAssistenti {

    /** {@return gli interruttori dei tre ruoli, nell'ordine Banco, OPT, operatori} */
    List<ImpostazioneRuolo> ruoli();

    /**
     * Cambia l'interruttore di un ruolo, solo se la revisione è ancora quella letta.
     *
     * @return falso se un altro utente l'ha cambiato nel frattempo
     */
    boolean aggiornaRuolo(RuoloUtente ruolo, boolean attivi, long versioneLetta, UUID autore, Instant istante);

    /** {@return i domini ammessi, in ordine alfabetico} */
    List<DominioAmmesso> domini();

    /** @return falso se il dominio era già nell'elenco */
    boolean aggiungiDominio(String host, UUID autore, Instant istante);

    /** @return falso se il dominio non era nell'elenco */
    boolean togliDominio(String host);

    /**
     * Salva un nuovo collegamento con l'impronta del suo primo token di rinnovo.
     *
     * @param collegamento collegamento appena autorizzato
     * @param impronta impronta SHA-256 del token di rinnovo
     * @param emessoIl emissione del token di rinnovo
     */
    void aggiungi(Collegamento collegamento, String impronta, Instant emessoIl);

    /**
     * Sostituisce il token di rinnovo di un collegamento attivo: quello vecchio diventa il precedente.
     *
     * @return falso se il collegamento non è attivo o il token attuale non è più quello indicato
     */
    boolean ruota(String id, String improntaAttuale, String nuovaImpronta, Instant emessoIl, Instant scadeIl);

    /** {@return il collegamento con questo identificativo, anche revocato} */
    Optional<Collegamento> collegamento(String id);

    /** {@return il collegamento il cui token di rinnovo attuale ha questa impronta} */
    Optional<Collegamento> perRinnovo(String impronta);

    /** {@return l'identificativo del collegamento il cui token di rinnovo precedente ha questa impronta} */
    Optional<String> perRinnovoPrecedente(String impronta);

    /** {@return i collegamenti dell'account, dal più recente} */
    List<Collegamento> collegamentiDi(UUID accountId);

    /** Revoca il collegamento, se non è già revocato. @return falso se era già revocato o non esiste */
    boolean revoca(String id, Instant istante);

    /** Segna l'ultima chiamata dell'assistente. */
    void segnaUso(String id, Instant istante);
}
