package it.unina.picus.catalogo.api;

import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Consultazione delle fasce pubblicate da una OPT, per la OPT stessa e per il Banco (#264). Restituisce soltanto
 * le fasce delle offerte correnti di misure attive; una OPT senza calendario ha elenchi vuoti.
 */
public interface CalendarioOffertaApi {

    /**
     * Elenca le fasce della OPT, eventualmente per una sola misura.
     *
     * @param attore identità verificata della OPT titolare o del Banco
     * @param optId OPT di cui leggere le fasce
     * @param misuraId misura offerta, oppure {@code null} per tutte
     * @return fasce ordinate per misura, orario di inizio e identificativo
     * @throws SecurityException se l'attore non è il Banco né la OPT titolare
     */
    List<Fascia> elencoFasce(IdentitaAutenticata attore, UUID optId, Long misuraId);

    /**
     * Calcola le occorrenze delle fasce della OPT per una misura nel periodo indicato.
     *
     * @param attore identità verificata della OPT titolare o del Banco
     * @param optId OPT di cui leggere il calendario
     * @param misuraId misura offerta
     * @param dal primo giorno, oppure {@code null} per oggi nel fuso di Roma
     * @param al ultimo giorno, oppure {@code null} per quattro settimane dal primo
     * @return occorrenze ordinate per inizio e fascia
     * @throws SecurityException se l'attore non è il Banco né la OPT titolare
     * @throws PeriodoNonValidoException se il periodo non è valido o supera
     *         {@value FasceOpt.Periodo#MASSIMO_GIORNI} giorni
     */
    List<Occorrenza> occorrenze(IdentitaAutenticata attore, UUID optId, long misuraId, LocalDate dal, LocalDate al);
}
