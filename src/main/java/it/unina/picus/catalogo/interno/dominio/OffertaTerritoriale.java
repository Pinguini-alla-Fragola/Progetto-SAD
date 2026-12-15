package it.unina.picus.catalogo.interno.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;

/**
 * Porta di persistenza del dominio per l'offerta delle OPT e le adiacenze tra comuni.
 *
 * <p>I metodi di blocco agiscono nella transazione del chiamante e vanno usati nell'ordine
 * misura, profilo, offerta, adiacenza, lo stesso della ricerca erogatori.</p>
 */
public interface OffertaTerritoriale {

    /**
     * Legge le dichiarazioni correnti dell'OPT, comprese quelle per misure disattivate.
     *
     * @param optId account organizzativo titolare
     * @return dichiarazioni correnti ordinate per identificativo della misura
     */
    List<OffertaOpt> elencoOffertaOpt(UUID optId);

    /**
     * Registra o riattiva una dichiarazione. Richiede una transazione attiva.
     *
     * @param optId account organizzativo titolare
     * @param voce misura già verificata, con modalità e orari da sostituire
     */
    void registraOffertaOpt(UUID optId, OffertaOpt voce);

    /**
     * Cambia la modalità di una dichiarazione corrente lasciando com'erano gli orari. Richiede una transazione attiva.
     *
     * @param optId account organizzativo titolare
     * @param misuraId misura offerta
     * @param tramiteProfessionista nuova modalità di erogazione
     * @return vero se la dichiarazione corrente esiste ed è stata aggiornata
     */
    boolean cambiaModalitaOpt(UUID optId, long misuraId, boolean tramiteProfessionista);

    /**
     * Sostituisce gli orari di una dichiarazione corrente se nessuno li ha cambiati dopo la versione letta, e ne
     * incrementa la versione. Richiede una transazione attiva.
     *
     * @param optId account organizzativo titolare
     * @param misuraId misura offerta
     * @param fasce nuovi orari, già normalizzati
     * @param versioneLetta versione degli orari che il client ha modificato
     * @return esito della sostituzione
     */
    EsitoOrari sostituisciOrari(UUID optId, long misuraId, List<FasciaSettimanale> fasce, int versioneLetta);

    /**
     * Legge gli orari di una sola dichiarazione corrente.
     *
     * @param optId account organizzativo titolare
     * @param misuraId misura offerta
     * @return orari ordinati, vuoti per un'offerta storica da completare; nulla se la misura non è offerta
     */
    Optional<List<FasciaSettimanale>> orariOffertaOpt(UUID optId, long misuraId);

    /** Esiti della sostituzione degli orari di una misura. */
    enum EsitoOrari {
        /** Orari sostituiti e versione incrementata. */
        SALVATI,
        /** La OPT non offre la misura, o l'ha ritirata. */
        OFFERTA_ASSENTE,
        /** Gli orari sono cambiati dopo la lettura del client. */
        VERSIONE_SUPERATA
    }

    /**
     * Ritira una dichiarazione corrente conservando la riga e i suoi riferimenti. Richiede una
     * transazione attiva.
     *
     * @param optId account organizzativo titolare
     * @param misuraId misura da ritirare
     * @return vero se è stata ritirata una dichiarazione corrente
     */
    boolean ritiraOffertaOpt(UUID optId, long misuraId);

    /**
     * Cerca le OPT che hanno una dichiarazione corrente per la misura.
     *
     * @param misuraId identificativo della misura
     * @return identificativi delle OPT con offerta corrente
     */
    List<UUID> optAttivePerMisura(long misuraId);

    /**
     * Cerca i comuni confinanti con quello indicato.
     *
     * @param comune codice del comune di riferimento
     * @return codici dei comuni limitrofi
     */
    List<String> comuniLimitrofi(String comune);

    /**
     * Protegge la dichiarazione corrente da ritiro o cancellazione concorrenti.
     *
     * @param optId account organizzativo titolare
     * @param misuraId identificativo della misura
     * @return vero se la dichiarazione corrente esiste ed è bloccata
     */
    boolean bloccaOfferta(UUID optId, long misuraId);

    /**
     * Protegge il legame territoriale usato dalla verifica di compatibilità.
     *
     * @param primo codice del primo comune
     * @param secondo codice del secondo comune
     * @return vero se il legame esiste ed è bloccato
     */
    boolean bloccaAdiacenza(String primo, String secondo);
}
