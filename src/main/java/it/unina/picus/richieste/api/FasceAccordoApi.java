package it.unina.picus.richieste.api;

import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.catalogo.api.PeriodoNonValidoException;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Fasce dell'erogatore assegnato che il Banco consulta in «Registra l'accordo» (#264). Le fasce sono un riferimento:
 * il Banco può usarne una per data e ora oppure inserirle a mano, e solo lui conferma l'accordo.
 */
public interface FasceAccordoApi {

    /**
     * Elenca le occorrenze future delle fasce che l'erogatore assegnato ha pubblicato per la misura della richiesta,
     * con la sola modalità che l'assegnazione ammette per l'accordo.
     *
     * @param attore identità verificata del Banco
     * @param richiestaId richiesta In programmazione
     * @param dal primo giorno, oppure {@code null} per oggi nel fuso di Roma
     * @param al ultimo giorno, oppure {@code null} per quattro settimane dal primo
     * @return occorrenze ordinate per inizio; vuoto se l'erogatore non ha pubblicato fasce per la misura
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la richiesta non esiste
     * @throws IllegalStateException se la richiesta non è In programmazione con erogatore assegnato
     * @throws PeriodoNonValidoException se il periodo non è valido
     */
    List<Occorrenza> fasceAccordo(IdentitaAutenticata attore, UUID richiestaId, LocalDate dal, LocalDate al);
}
