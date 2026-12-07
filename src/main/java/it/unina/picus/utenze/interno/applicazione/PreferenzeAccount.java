package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.dominio.InizialiAccount;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/** Dati personali dell'account mostrati nella testata delle pagine e tema dell'interfaccia che ha scelto. */
public interface PreferenzeAccount {

    /**
     * Legge nome, ruolo, tema e versione dell'eventuale foto dell'account.
     *
     * @param accountId account della sessione
     * @return i dati della testata, oppure vuoto se l'account non esiste più
     */
    Optional<Intestazione> intestazione(UUID accountId);

    /**
     * Salva il tema scelto dall'account. Il chiamante passa sempre l'account della sessione: nessuno sceglie il tema
     * per un altro.
     *
     * @param accountId account della sessione
     * @param tema tema dell'elenco
     * @throws UtenzaNonTrovataException se l'account non esiste più
     */
    void scegliTema(UUID accountId, TemaInterfaccia tema);

    /**
     * Dati della testata.
     *
     * @param accountId identificativo dell'account della sessione
     * @param nome nome visualizzato
     * @param ruolo ruolo dell'account
     * @param tema tema scelto
     * @param fotoVersione versione della foto dell'OPT, oppure {@code null} se assente
     */
    record Intestazione(UUID accountId, String nome, RuoloUtente ruolo, TemaInterfaccia tema, Long fotoVersione) {

        /** @return iniziali del nome per il cerchio del menu */
        public String iniziali() {
            return InizialiAccount.di(nome);
        }
    }
}
