package it.unina.picus.agenti.interno.applicazione;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Conservazione delle azioni preparate dagli assistenti. Ogni passaggio di stato è un solo comando condizionato allo
 * stato atteso: due conferme dello stesso link non eseguono l'azione due volte.
 */
public interface ArchivioAzioni {

    /**
     * Serializza le preparazioni dello stesso account fino al termine della transazione.
     * Il blocco precede il conteggio e vale anche quando non ci sono ancora righe in attesa.
     *
     * @param accountId account per cui si prenota il posto
     */
    void bloccaPreparazione(UUID accountId);

    /** Salva un'azione appena preparata, in attesa di conferma. */
    void aggiungi(AzionePreparata azione);

    /** {@return l'azione con questo identificativo, in qualsiasi stato} */
    Optional<AzionePreparata> azione(UUID id);

    /**
     * @param accountId account
     * @param adesso momento della lettura
     * @return azioni dell'account che aspettano conferma, non scadute e con l'assistente ancora collegato, dalla più
     *         recente
     */
    List<AzionePreparata> inAttesaDi(UUID accountId, Instant adesso);

    /**
     * Passa un'azione da in attesa a in corso se appartiene all'account e al ruolo indicati, è ancora valida
     * e l'assistente è collegato. Verifica nella stessa operazione che nel database il ruolo sia attivo e il dominio
     * dell'assistente ancora ammesso e acceso.
     *
     * @param host dominio del client che ha preparato l'azione, in minuscolo
     * @return falso se una di queste condizioni non vale, anche perché un'altra conferma è arrivata prima
     */
    boolean avvia(UUID id, UUID accountId, RuoloUtente ruolo, String host, Instant adesso);

    /** Registra l'esito di un'azione in corso: eseguita o non riuscita. */
    void concludi(UUID id, StatoAzione stato, String esito, Instant istante);

    /** Dopo un rollback registra il rifiuto solo se l’azione non è stata consumata nel frattempo. */
    boolean respingi(UUID id, String esito, Instant istante);

    /**
     * Annulla un'azione dell'account ancora in attesa.
     *
     * @return falso se non è dell'account o non è più in attesa
     */
    boolean annulla(UUID id, UUID accountId, String esito, Instant istante);

    /**
     * Elimina un lotto di azioni preparate prima del limite.
     *
     * @return quante ne ha eliminate
     */
    int eliminaPrimaDi(Instant limite, int lotto);
}
