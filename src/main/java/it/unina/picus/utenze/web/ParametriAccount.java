package it.unina.picus.utenze.web;

import java.util.Map;

import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco.RicercaAccount;

/** Parametri degli elenchi paginati degli account: testo, ruolo, stato, pagina e dimensione, tutti facoltativi. */
final class ParametriAccount {

    /** Stati ammessi nel filtro, con il nome dell'enum in minuscolo come nelle altre liste. */
    static final Map<String, StatoUtenza> STATI = Map.of(
            "attivo", StatoUtenza.ATTIVO,
            "in_attesa_di_attivazione", StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE,
            "revocato", StatoUtenza.REVOCATO);

    private static final Map<String, RuoloUtente> RUOLI = Map.of(
            "opt", RuoloUtente.OPT,
            "operatore", RuoloUtente.OPERATORE);

    private ParametriAccount() {
    }

    /**
     * Legge la ricerca nell'elenco della pagina Account.
     *
     * @return ricerca da eseguire
     * @throws it.unina.picus.shared.ParametriElencoNonValidiException se un parametro non è ammesso
     */
    static RicercaAccount leggi(String testo, String ruolo, String stato, String pagina, String dimensione) {
        ParametriElenco parametri = new ParametriElenco();
        String cercato = parametri.testo(testo);
        RuoloUtente filtroRuolo = parametri.scelta("ruolo", ruolo, RUOLI);
        StatoUtenza filtroStato = parametri.scelta("stato", stato, STATI);
        Paginazione paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        return new RicercaAccount(cercato, filtroRuolo, filtroStato, paginazione);
    }
}
