package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;
import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.InizialiAccount;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;

/** Dati personali dell'account mostrati nella testata delle pagine, tema e aspetto dell'interfaccia che ha scelto. */
public interface PreferenzeAccount {

    /**
     * Legge nome, ruolo, tema, aspetto e versione dell'eventuale foto dell'account.
     *
     * @param accountId account della sessione
     * @return i dati della testata, oppure vuoto se l'account non esiste più
     */
    Optional<Intestazione> intestazione(UUID accountId);

    /**
     * Salva tema e aspetto scelti dall'account, sempre insieme. Il chiamante passa sempre l'account della sessione:
     * nessuno sceglie l'interfaccia per un altro.
     *
     * @param accountId account della sessione
     * @param tema tema dell'elenco
     * @param aspetto aspetto dell'elenco
     * @throws UtenzaNonTrovataException se l'account non esiste più
     */
    void scegliInterfaccia(UUID accountId, TemaInterfaccia tema, AspettoInterfaccia aspetto);

    /**
     * Dati della testata.
     *
     * @param accountId identificativo dell'account della sessione
     * @param nome nome visualizzato
     * @param ruolo ruolo dell'account
     * @param tema tema scelto
     * @param aspetto aspetto scelto
     * @param fotoVersione versione della foto dell'OPT, oppure {@code null} se assente
     */
    record Intestazione(UUID accountId, String nome, RuoloUtente ruolo, TemaInterfaccia tema,
            AspettoInterfaccia aspetto, Long fotoVersione) {

        /** @return iniziali del nome per il cerchio del menu */
        public String iniziali() {
            return InizialiAccount.di(nome);
        }
    }
}
