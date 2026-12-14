package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Il Banco corregge denominazione e comune di un'OPT: sono i dati che l'OPT non può cambiare dal suo profilo. */
public interface AnagraficaOptBanco {

    /**
     * Sostituisce denominazione e comune di un'OPT attiva o in attesa di attivazione. Se il comune cambia, la sede
     * salvata dall'OPT non vale più e si cancella; la foto resta.
     *
     * @param attore identità che chiede la modifica, che deve essere il Banco
     * @param accountId account dell'OPT
     * @param nome nuova denominazione
     * @param comune codice del comune nel catalogo
     * @return dati salvati
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è il Banco
     * @throws it.unina.picus.utenze.api.UtenzaNonTrovataException se l'account non esiste
     * @throws it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException se l'account non è di un'OPT o è
     *         revocato
     * @throws DatiOptNonValidiException se un campo non è valido o il comune non esiste
     */
    AnagraficaOpt aggiorna(IdentitaAutenticata attore, UUID accountId, String nome, String comune);

    /**
     * Denominazione e comune dopo la modifica.
     *
     * @param accountId account dell'OPT
     * @param nome denominazione salvata
     * @param comuneCodice codice del comune nel catalogo
     * @param sedeCancellata vero se il cambio di comune ha cancellato la sede indicata dall'OPT
     */
    record AnagraficaOpt(UUID accountId, String nome, String comuneCodice, boolean sedeCancellata) {}
}
