package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/** Porta verso la persistenza per denominazione e comune di un'OPT, usata da {@link AnagraficaOptBanco}. */
public interface ArchivioAnagraficaOpt {

    /** @return anagrafiche delle OPT attive e in attesa, ordinate per codice struttura */
    List<AnagraficaCsv> anagraficheEsportabili();

    /** Proiezione dei soli campi necessari all'esportazione. */
    record AnagraficaCsv(String codiceStruttura, String nome, String comuneCodice, String email) {}

    /** Identifica anche le OPT revocate, che il CSV non può ricreare. */
    Optional<UUID> cercaAccountPerCodiceStruttura(String codiceStruttura);

    /** Legge i dati per l'anteprima senza acquisire il lock di modifica. */
    Optional<AnagraficaAttuale> leggi(UUID accountId);

    /** Verifica se un altro account utilizza l'email proposta nel file. */
    boolean emailOccupata(String email);

    /**
     * Prende il lock dell'account, come gli altri cambi fatti dal Banco, e ne legge i dati che servono alla modifica.
     *
     * @param accountId account da modificare
     * @return dati attuali, vuoto se l'account non esiste
     */
    Optional<AnagraficaAttuale> bloccaPerAggiornare(UUID accountId);

    /**
     * Salva denominazione e comune dell'account già bloccato. Se il comune cambia, la sede indicata dall'OPT si
     * cancella.
     *
     * @param accountId account dell'OPT
     * @param nome denominazione già validata
     * @param comuneCodice codice canonico del comune
     * @return vero se una sede salvata è stata cancellata
     */
    boolean salva(UUID accountId, String nome, String comuneCodice);

    /**
     * Dati dell'account per il confronto e l'aggiornamento.
     *
     * @param ruolo ruolo dell'account
     * @param revocato vero se l'account è revocato
     * @param nome denominazione attuale
     * @param email email di accesso
     * @param codiceStruttura codice struttura dell'OPT, {@code null} se l'account non ha un profilo OPT
     * @param comuneCodice comune attuale dell'OPT, {@code null} se l'account non ha un profilo OPT
     * @param sede dati che il cambio di comune eliminerebbe, {@code null} in assenza di sede
     */
    record AnagraficaAttuale(RuoloUtente ruolo, boolean revocato, String nome, String email, String codiceStruttura,
            String comuneCodice, Sede sede) {}

    /** Dati usati per riconoscere la sede anche quando cambia solo una coordinata. */
    record Sede(String indirizzo, Double latitudine, Double longitudine) {}
}
