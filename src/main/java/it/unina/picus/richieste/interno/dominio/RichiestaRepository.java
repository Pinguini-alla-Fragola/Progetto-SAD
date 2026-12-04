package it.unina.picus.richieste.interno.dominio;

import java.util.List;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import java.util.Map;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.Paginazione;

/** Porta di persistenza del modulo Richieste. */
public interface RichiestaRepository {
    /**
     * Registra atomicamente l'invio, con la sua prima riga nello storico, oppure restituisce
     * quello già presente con la stessa chiave.
     */
    RichiestaDiMisura registra(RichiestaDiMisura richiesta);

    /** Cerca una pratica senza modificarla. */
    Optional<RichiestaDiMisura> cercaPerId(UUID id);

    /** Cerca più pratiche in una sola lettura; gli identificativi sconosciuti sono ignorati. */
    List<RichiestaDiMisura> cercaPerIds(Collection<UUID> ids);

    /**
     * Verifica l'esistenza di una pratica senza caricarne i dettagli.
     *
     * @param id identificativo della pratica
     * @return se la pratica esiste
     */
    boolean esiste(UUID id);

    /**
     * Cerca e blocca in scrittura le richieste In programmazione o Confermate assegnate
     * all'erogatore indicato, ordinate per id per prevenire deadlock.
     */
    List<RichiestaDiMisura> cercaPerAggiornamentoDaErogatore(UUID erogatoreId);
    /** Rilegge e blocca la pratica fino alla fine della transazione chiamante. */
    Optional<RichiestaDiMisura> cercaPerAggiornamento(UUID id);

    /**
     * Salva la transizione della pratica già bloccata nella stessa transazione, solo se lo stato
     * salvato è ancora quello da cui la transizione è partita, e la aggiunge allo storico.
     *
     * @param statoAtteso stato della pratica letta prima della transizione
     * @param richiesta pratica dopo la transizione
     * @param origine autore e istante della transizione
     * @return {@code false} se lo stato salvato non è {@code statoAtteso}: in quel caso nulla cambia
     */
    boolean aggiorna(StatoRichiesta statoAtteso, RichiestaDiMisura richiesta, OrigineTransizione origine);

    /**
     * Legge dallo storico quando le pratiche indicate sono entrate nello stato letto dal chiamante.
     * Lo stato va passato insieme all'identificativo: se nel frattempo la pratica è cambiata,
     * l'istante resta quello dello stato letto.
     *
     * @param statiLetti stato letto di ciascuna pratica
     * @return istante dell'ultima transizione verso lo stato letto; mancano le pratiche sconosciute
     *         e quelle il cui stato è precedente allo storico
     */
    Map<UUID, Instant> entrateNegliStati(Map<UUID, StatoRichiesta> statiLetti);

    /** Conta gli appuntamenti confermati futuri per erogatore con una query aggregata. */
    Map<UUID, Integer> carichiConfermati(Instant da);

    /** Cerca un invio nel solo perimetro della OPT titolare. */
    Optional<RichiestaDiMisura> cercaPerInvio(UUID titolareId, UUID riferimentoInvio);

    /**
     * Legge una pagina delle pratiche della OPT, in ordine di invio stabile.
     *
     * @param titolareId account della OPT titolare
     * @param filtro stato, parole cercate e verso dell'ordinamento
     * @param pagina pagina da leggere
     * @return pratiche della pagina
     */
    List<RichiestaDiMisura> cercaPerTitolare(UUID titolareId, FiltroRichieste filtro, Paginazione pagina);

    /** Conta le pratiche della OPT che rispettano il filtro, in tutte le pagine. */
    long contaPerTitolare(UUID titolareId, FiltroRichieste filtro);

    /**
     * Legge una pagina delle sole pratiche aperte, in ordine di invio stabile.
     *
     * @param filtro stato, parole cercate e verso dell'ordinamento
     * @param pagina pagina da leggere
     * @return pratiche della pagina
     */
    List<RichiestaDiMisura> codaBanco(FiltroRichieste filtro, Paginazione pagina);

    /** Conta le pratiche aperte che rispettano il filtro, in tutte le pagine. */
    long contaCodaBanco(FiltroRichieste filtro);

    /** Conta le pratiche aperte per stato, senza filtri; uno stato senza pratiche vale zero. */
    Map<StatoRichiesta, Long> contaCodaPerStato();
}
