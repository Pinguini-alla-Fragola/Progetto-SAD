package it.unina.picus.catalogo.interno.dominio;

import java.util.List;
import java.util.UUID;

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
     * @param misuraId misura da offrire, già verificata e bloccata dal chiamante
     * @param tramiteProfessionista indica il ricorso a un professionista esterno
     */
    void registraOffertaOpt(UUID optId, long misuraId, boolean tramiteProfessionista);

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
