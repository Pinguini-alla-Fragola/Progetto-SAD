package it.unina.picus.catalogo.api;

import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import java.util.List;
import java.util.NoSuchElementException;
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
     * Ritira l'offerta della OPT autenticata per la misura, conservando i riferimenti storici.
     *
     * @param attore identità verificata dell'account organizzativo titolare
     * @param misuraId identificativo della misura da ritirare
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws NoSuchElementException se la OPT non ha un'offerta corrente per la misura
     */
    void ritiraOffertaOpt(IdentitaAutenticata attore, long misuraId);
}
