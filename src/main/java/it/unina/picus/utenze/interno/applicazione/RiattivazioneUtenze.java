package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;

/** Il Banco riattiva un'OPT o un operatore revocato, sulla stessa utenza (#410). */
public interface RiattivazioneUtenze {

    /**
     * Riporta l'account allo stato che aveva prima della revoca: attivo se aveva già scelto una password, in attesa
     * di attivazione altrimenti. Sessioni, link e passkey annullati dalla revoca restano annullati: si entra con un
     * nuovo accesso. Un'OPT riattivata entro la conservazione ritrova il profilo; dopo, sede, foto e referente
     * sono scaduti e il profilo riparte vuoto. Allo stesso modo un operatore ritrova i comuni di lavoro indicati nel
     * profilo solo entro la conservazione; dopo, riparte dal solo comune scelto dal Banco. Chi torna in attesa riceve
     * subito un nuovo link di attivazione.
     *
     * @param attore identità che chiede la riattivazione, che deve essere il Banco
     * @param accountId account da riattivare
     * @param ruolo ruolo atteso dell'account, {@link RuoloUtente#OPT} o {@link RuoloUtente#OPERATORE}
     * @return esito della riattivazione
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     * @throws it.unina.picus.utenze.api.UtenzaNonTrovataException se l'account non esiste
     * @throws it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException se il ruolo è diverso o l'account non è
     *         revocato, per esempio perché riattivato da un'altra richiesta
     */
    Riattivazione riattiva(IdentitaAutenticata attore, UUID accountId, RuoloUtente ruolo);

    /** Che cosa ritrova l'account riattivato nel proprio profilo. */
    enum Profilo {
        /** Il profilo è quello di prima della revoca. */
        CONSERVATO,
        /**
         * La conservazione era finita: sono stati svuotati sede, foto e referente dell'OPT, o i comuni di lavoro
         * dell'operatore.
         */
        SVUOTATO
    }

    /**
     * Esito della riattivazione.
     *
     * @param accountId account riattivato, lo stesso di prima della revoca
     * @param ruolo ruolo dell'account
     * @param stato stato dopo la riattivazione
     * @param profilo che cosa ritrova nel profilo
     * @param invito esito del nuovo link di attivazione per chi torna in attesa, altrimenti {@code null}
     */
    record Riattivazione(UUID accountId, RuoloUtente ruolo, StatoUtenza stato, Profilo profilo, Esito invito) {}
}
