package it.unina.picus.catalogo.api;

import it.unina.picus.catalogo.api.CatalogoApi.FasciaSettimanale;
import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/** Operazioni sull'offerta delle OPT, utilizzabili indipendentemente dal resto del Catalogo. */
public interface GestioneOffertaOptApi {
    /**
     * Consulta l'offerta corrente di una OPT come titolare o Banco.
     *
     * @param attore identità verificata della OPT titolare o del Banco di coordinamento
     * @param optId account dell'OPT di cui consultare l'offerta
     * @return misure e caratteristiche dell'offerta, eventualmente nessuna
     * @throws SecurityException se l'attore non è autorizzato
     * @throws NoSuchElementException se l'account OPT è sconosciuto
     */
    List<OffertaOpt> elencoOffertaOpt(IdentitaAutenticata attore, UUID optId);

    /**
     * Salva in una transazione la modalità e gli orari delle misure indicate.
     *
     * @param attore identità verificata della OPT titolare
     * @param offerte misure attive, ciascuna con almeno una fascia
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws IllegalArgumentException se una misura non è offribile o manca un orario
     */
    void registraOfferteOpt(IdentitaAutenticata attore, List<OffertaOpt> offerte);

    /**
     * Legge gli orari di una sola misura offerta, per chi deve fissare un appuntamento con la OPT.
     *
     * @param attore identità verificata della OPT titolare o del Banco di coordinamento
     * @param optId account dell'OPT
     * @param misuraId misura offerta
     * @return orari ordinati, vuoti per un'offerta storica da completare; nulla se la misura non è offerta
     * @throws SecurityException se l'attore non è autorizzato
     */
    Optional<List<FasciaSettimanale>> orariOffertaOpt(IdentitaAutenticata attore, UUID optId, long misuraId);

    /**
     * Cambia la modalità di erogazione di una misura già offerta, lasciando com'erano gli orari.
     *
     * @param attore identità verificata della OPT titolare
     * @param misuraId misura offerta
     * @param tramiteProfessionista nuova modalità
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws NoSuchElementException se la OPT non offre la misura
     */
    void cambiaModalitaOpt(IdentitaAutenticata attore, long misuraId, boolean tramiteProfessionista);

    /**
     * Sostituisce gli orari di una misura già offerta, se nessuno li ha cambiati dopo la versione letta.
     *
     * @param attore identità verificata della OPT titolare
     * @param misuraId misura offerta
     * @param fasce nuovi orari, almeno una fascia
     * @param versioneLetta versione degli orari che il client ha modificato
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws NoSuchElementException se la OPT non offre la misura
     * @throws IllegalStateException se gli orari sono cambiati dopo la lettura
     */
    void aggiornaOrariOpt(IdentitaAutenticata attore, long misuraId, List<FasciaSettimanale> fasce, int versioneLetta);

    /**
     * Ritira l'offerta della OPT autenticata per la misura, conservando i riferimenti storici.
     *
     * @param attore identità verificata dell'account organizzativo titolare
     * @param misuraId identificativo della misura da ritirare
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws NoSuchElementException se la OPT non ha un'offerta corrente per la misura
     */
    void ritiraOffertaOpt(IdentitaAutenticata attore, long misuraId);
}
