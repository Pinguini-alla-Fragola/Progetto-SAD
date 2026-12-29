package it.unina.picus.agenti.interno.applicazione;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneConferma;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.agenti.interno.dominio.ModalitaConferma;
import it.unina.picus.agenti.interno.dominio.TentativoCollegamento;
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

    /** {@return gli assistenti ammessi, accesi e spenti, in ordine alfabetico di dominio} */
    List<DominioAmmesso> domini();

    /**
     * Ammette un dominio, acceso. Se c'è già, lo riaccende e ne completa il nome se mancava.
     *
     * @param host dominio normalizzato
     * @param nome nome dal documento del client; {@code null} se non noto
     * @return falso se il dominio era già nell'elenco
     */
    boolean aggiungiDominio(String host, String nome, UUID autore, Instant istante);

    /** @return falso se il dominio non è nell'elenco */
    boolean impostaAttivo(String host, boolean attivo);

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

    /**
     * Revoca i collegamenti non ancora revocati di un account a un client, per far posto a uno nuovo. Prima prende un
     * blocco per account e client che dura fino alla fine della transazione: due sostituzioni contemporanee si
     * mettono in fila e la seconda revoca il collegamento appena aggiunto dalla prima.
     *
     * @return identificativi dei collegamenti appena revocati
     */
    List<String> revocaDelClient(UUID accountId, String clientId, Instant istante);

    /** Revoca il collegamento, se non è già revocato. @return falso se era già revocato o non esiste */
    boolean revoca(String id, Instant istante);

    /** Segna l'ultima chiamata dell'assistente. */
    void segnaUso(String id, Instant istante);

    /** {@return i collegamenti non revocati e non scaduti di tutti gli account, dal più recente} */
    List<Collegamento> collegamentiAttivi(Instant adesso);

    /**
     * Registra un tentativo di collegamento da un dominio non ammesso. Se l'account ha già un tentativo in sospeso per
     * lo stesso dominio, ne aggiorna l'ora e, se ora è noto, il nome.
     *
     * @return vero se il tentativo è nuovo
     */
    boolean registraTentativo(String host, String nome, UUID accountId, RuoloUtente ruolo, Instant istante);

    /** {@return i tentativi in sospeso, dal più recente, al più {@code massimo}} */
    List<TentativoCollegamento> tentativi(int massimo);

    /** {@return il tentativo in sospeso con questo identificativo} */
    Optional<TentativoCollegamento> tentativo(UUID id);

    /** {@return se c'è già un tentativo in sospeso per il dominio} */
    boolean tentativoInSospeso(String host);

    /** {@return i domini dei tentativi in sospeso dell'account} */
    List<String> dominiInSospeso(UUID accountId);

    /** Mette in fila, fino alla fine della transazione, le registrazioni di tentativi dello stesso account. */
    void bloccaTentativi(UUID accountId);

    /**
     * Chiude i tentativi in sospeso del dominio: ammesso o ignorato, non compare più in «Da decidere».
     *
     * @return numero di tentativi chiusi
     */
    int decidiTentativi(String host, Instant istante);

    /**
     * Elimina un lotto di collegamenti revocati o scaduti prima del limite, con le azioni che hanno preparato.
     *
     * @return numero di collegamenti eliminati
     */
    int eliminaCollegamentiChiusiPrimaDi(Instant limite, int lotto);

    /**
     * Elimina un lotto di tentativi decisi dal Banco prima del limite. Quelli in sospeso restano.
     *
     * @return numero di tentativi eliminati
     */
    int eliminaTentativiDecisiPrimaDi(Instant limite, int lotto);

    /** {@return dove si confermano le azioni} */
    ImpostazioneConferma conferma();

    /**
     * Cambia dove si confermano le azioni, solo se la revisione è ancora quella letta.
     *
     * @return falso se un altro utente l'ha cambiata nel frattempo
     */
    boolean aggiornaConferma(ModalitaConferma modalita, long versioneLetta, UUID autore, Instant istante);
}
