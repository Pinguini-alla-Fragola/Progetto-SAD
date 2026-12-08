package it.unina.picus.utenze.interno.applicazione;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.dominio.FinestraRipristino;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;

/** Casi d'uso amministrativi e area personale degli account, usati solo dagli adattatori web di Utenze. */
public interface AmministrazioneUtenze {

    /**
     * Elenca gli account di un ruolo per le scelte del Banco, in qualsiasi stato, senza referente né revoca.
     *
     * @param ruolo ruolo degli account da elencare
     * @return account amministrativi del ruolo richiesto, eventualmente nessuno
     */
    List<AccountAmministrativo> elencoAccountPerRuolo(RuoloUtente ruolo);

    /**
     * Legge l'anagrafica dell'OPT attiva associata all'identità autenticata.
     *
     * @param identita identità ricavata dal server, senza identificativi forniti dal client
     * @return profilo dell'organizzazione corrente, se disponibile
     */
    Optional<ProfiloOrganizzazione> consultaPropriaOpt(IdentitaAutenticata identita);

    /**
     * Revoca l'accesso di una OPT attiva o in attesa di attivazione e invalida gli inviti pendenti.
     *
     * @param attore identità che chiede la revoca, che deve essere il Banco
     * @param optAccountId identificativo dell'account OPT da revocare
     * @throws UtenzaNonTrovataException se l'account non esiste
     * @throws OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account è già revocato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    void revocaUtenzaOpt(IdentitaAutenticata attore, UUID optAccountId);

    /**
     * Revoca l'accesso di un operatore attivo o in attesa di attivazione e invalida gli inviti pendenti.
     *
     * @param attore identità che chiede la revoca, che deve essere il Banco
     * @param operatoreAccountId identificativo dell'account operatore da revocare
     * @throws UtenzaNonTrovataException se l'account non esiste
     * @throws OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account è già revocato
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     */
    void revocaUtenzaOperatore(IdentitaAutenticata attore, UUID operatoreAccountId);

    /**
     * Anagrafica visibile alla sola OPT titolare nella propria area di lavoro.
     *
     * @param email indirizzo istituzionale di accesso
     * @param codiceStruttura identificativo dell'organizzazione
     * @param comuneCodice comune della sede
     * @param referente persona di riferimento, oppure {@code null} se l'OPT non l'ha ancora indicata
     * @param sede via e numero civico della sede, oppure {@code null} se l'OPT non l'ha ancora scelta
     * @param orariApertura orari di apertura, oppure {@code null} se non indicati
     */
    record ProfiloOrganizzazione(String email, String codiceStruttura, String comuneCodice, ReferenteOpt referente,
            String sede, String orariApertura) {}

    /**
     * Dati di un account per le operazioni amministrative del Banco.
     *
     * @param id identificativo stabile dell'account
     * @param nomeVisualizzato nome mostrato nelle liste
     * @param email indirizzo associato all'account
     * @param riferimento codice struttura per una OPT o tipologia per un operatore, se disponibile
     * @param comuneCodice comune della OPT o territorio dell'operatore, se disponibile
     * @param ruolo ruolo dell'account
     * @param stato stato corrente dell'utenza
     * @param referente referente di una OPT, oppure {@code null} se non indicato o se l'elenco non lo riporta
     * @param orariApertura orari di apertura di una OPT, oppure {@code null} se non indicati o se l'elenco non li
     *        riporta
     * @param revoca revoca di un account revocato, oppure {@code null} se non revocato o se l'elenco non la riporta
     * @param creazione quando e da chi è stato creato, oppure {@code null} se l'elenco non lo riporta
     * @param invito link di attivazione ancora da usare, oppure {@code null} se non ce n'è o se l'elenco non lo
     *               riporta
     */
    record AccountAmministrativo(
            UUID id,
            String nomeVisualizzato,
            String email,
            String riferimento,
            String comuneCodice,
            RuoloUtente ruolo,
            StatoUtenza stato,
            ReferenteOpt referente,
            String orariApertura,
            RevocaAccount revoca,
            Creazione creazione,
            Invito invito
    ) {}

    /**
     * Creazione di un account. Gli account nati prima che si registrasse possono non avere né data né autore.
     *
     * @param il istante della creazione, oppure {@code null} se non registrato
     * @param autore nome dell'account del Banco che lo ha creato, oppure {@code null} se non registrato
     */
    record Creazione(Instant il, String autore) {}

    /**
     * Ultimo link di attivazione emesso e non ancora usato.
     *
     * @param inviatoIl istante in cui è stato emesso
     * @param scadenza istante in cui smette di valere
     */
    record Invito(Instant inviatoIl, Instant scadenza) {}

    /**
     * Revoca di un account, per dire al Banco che cosa ritrova chi viene riattivato.
     *
     * @param il istante della revoca, oppure {@code null} se non registrato
     * @param conservatoFinoAl primo istante in cui i dati sono scaduti, oppure {@code null} senza data di revoca
     * @param profiloConservato {@code true} se un'OPT riattivata ritrova il proprio profilo
     */
    record RevocaAccount(Instant il, Instant conservatoFinoAl, boolean profiloConservato) {

        /**
         * @param revocatoIl istante della revoca, oppure {@code null} se non registrato
         * @param finestra periodo di conservazione dopo la revoca
         * @param ora istante di riferimento
         * @return la revoca con le scadenze calcolate
         */
        static RevocaAccount di(Instant revocatoIl, FinestraRipristino finestra, Instant ora) {
            Instant fine = revocatoIl == null ? null : finestra.scadenza(revocatoIl);
            return new RevocaAccount(revocatoIl, fine, finestra.datiConservati(revocatoIl, ora));
        }
    }
}
