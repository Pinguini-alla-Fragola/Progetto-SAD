package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;

/** Il Banco cambia l'email di accesso di un'OPT sulla stessa utenza (#406). */
public interface CambioEmailOpt {

    /**
     * Sostituisce l'indirizzo di accesso di un'OPT attiva o in attesa di attivazione. Identità, dati e richieste
     * restano dell'account; i link di attivazione e di recupero già emessi smettono di valere. Un'OPT in attesa riceve
     * subito un nuovo link di attivazione al nuovo indirizzo.
     *
     * @param attore identità che chiede il cambio, che deve essere il Banco
     * @param optId account dell'OPT
     * @param nuovaEmail indirizzo inserito dal Banco
     * @return esito del cambio
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     * @throws it.unina.picus.utenze.api.UtenzaNonTrovataException se l'account non esiste
     * @throws it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException se l'account non è di un'OPT o è revocato
     * @throws DatiOptNonValidiException se l'indirizzo non è valido o è già quello dell'OPT
     * @throws EmailNonDisponibileException se l'indirizzo appartiene a un altro account
     */
    EmailCambiata cambia(IdentitaAutenticata attore, UUID optId, String nuovaEmail);

    /**
     * Esito del cambio di indirizzo.
     *
     * @param accountId account dell'OPT, lo stesso di prima
     * @param email nuovo indirizzo, in minuscolo
     * @param stato stato dell'account, invariato
     * @param invito esito del nuovo link di attivazione per un'OPT in attesa, altrimenti {@code null}
     */
    record EmailCambiata(UUID accountId, String email, StatoUtenza stato, Esito invito) {}
}
