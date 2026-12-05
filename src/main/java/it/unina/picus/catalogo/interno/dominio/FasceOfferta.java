package it.unina.picus.catalogo.interno.dominio;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;

import java.util.List;
import java.util.UUID;

/**
 * Porta di persistenza delle fasce pubblicate dalle OPT. Le letture restituiscono soltanto le fasce delle offerte
 * correnti di misure attive; i comandi agiscono solo sulle fasce della OPT e della misura indicate e richiedono una
 * transazione attiva, con il profilo della OPT già bloccato dal chiamante.
 */
public interface FasceOfferta {

    /**
     * Elenca le fasce della OPT per tutte le misure che offre.
     *
     * @param optId OPT titolare
     * @return fasce ordinate per misura, orario di inizio e identificativo
     */
    List<Fascia> elencoPerOpt(UUID optId);

    /**
     * Elenca le fasce della OPT per una misura.
     *
     * @param optId OPT titolare
     * @param misuraId misura offerta
     * @return fasce ordinate per orario di inizio e identificativo
     */
    List<Fascia> elencoPerMisura(UUID optId, long misuraId);

    /**
     * Salva una nuova fascia.
     *
     * @param optId OPT titolare, con offerta corrente per la misura
     * @param misuraId misura offerta
     * @param dati dati validati
     * @return fascia salvata con il suo identificativo
     */
    Fascia aggiungi(UUID optId, long misuraId, DatiFascia dati);

    /**
     * Sostituisce i dati di una fascia.
     *
     * @param optId OPT titolare
     * @param misuraId misura della fascia
     * @param fasciaId fascia da modificare
     * @param dati dati validati
     * @return vero se la fascia della OPT per la misura esisteva ed è stata aggiornata
     */
    boolean aggiorna(UUID optId, long misuraId, long fasciaId, DatiFascia dati);

    /**
     * Rimuove una fascia.
     *
     * @param optId OPT titolare
     * @param misuraId misura della fascia
     * @param fasciaId fascia da rimuovere
     * @return vero se la fascia della OPT per la misura esisteva ed è stata rimossa
     */
    boolean rimuovi(UUID optId, long misuraId, long fasciaId);

    /**
     * Rimuove tutte le fasce di un'offerta, per esempio quando la OPT la ritira.
     *
     * @param optId OPT titolare
     * @param misuraId misura dell'offerta
     */
    void rimuoviPerOfferta(UUID optId, long misuraId);
}
