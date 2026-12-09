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

    /**
     * Registra l'invio come {@link #registra(RichiestaDiMisura)}, con l'impronta della descrizione originale.
     *
     * @param richiesta pratica con la descrizione oscurata e un riferimento di invio
     * @param impronta impronta della descrizione prima dell'oscuramento
     * @return pratica registrata, oppure quella già presente con lo stesso riferimento
     */
    RichiestaDiMisura registra(RichiestaDiMisura richiesta, ImprontaDescrizione impronta);

    /** {@return impronta della descrizione originale, se la pratica è stata registrata con una} */
    Optional<ImprontaDescrizione> cercaImprontaDescrizione(UUID richiestaId);

    /**
     * Prende il riferimento di invio della OPT in modo condiviso fino al termine della transazione chiamante: le
     * registrazioni dello stesso riferimento non si aspettano a vicenda, mentre un rifiuto certo aspetta che finiscano.
     *
     * @param titolareId account della OPT
     * @param riferimentoInvio riferimento di invio
     */
    void bloccaRiferimentoPerRegistrazione(UUID titolareId, UUID riferimentoInvio);

    /**
     * Prende il riferimento di invio della OPT in modo esclusivo fino al termine della transazione chiamante: il
     * rifiuto certo aspetta le registrazioni in corso dello stesso riferimento, e quelle che arrivano dopo aspettano
     * lui.
     *
     * @param titolareId account della OPT
     * @param riferimentoInvio riferimento di invio
     */
    void bloccaRiferimentoPerRifiuto(UUID titolareId, UUID riferimentoInvio);

    /**
     * Chiude il riferimento di invio dopo un rifiuto certo; una seconda chiusura non cambia nulla.
     *
     * @param titolareId account della OPT
     * @param riferimentoInvio riferimento di invio senza richiesta registrata
     * @param istante istante del rifiuto
     */
    void registraRifiutoInvio(UUID titolareId, UUID riferimentoInvio, Instant istante);

    /** {@return se il riferimento di invio della OPT è stato chiuso da un rifiuto certo} */
    boolean invioRifiutato(UUID titolareId, UUID riferimentoInvio);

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

    /**
     * Legge dallo storico chi ha portato la pratica nello stato indicato, l'ultima volta che è successo.
     *
     * @param richiestaId pratica
     * @param stato stato di arrivo della transizione
     * @return autore e istante; vuoto se la transizione precede lo storico o non c'è
     */
    Optional<OrigineTransizione> origineIngresso(UUID richiestaId, StatoRichiesta stato);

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

    /**
     * Registra che l'account del Banco ha aperto la Coda: il suo contatore delle richieste nuove riparte da qui.
     *
     * @param accountId account del Banco
     * @param istante apertura
     */
    void registraAperturaCoda(UUID accountId, Instant istante);

    /**
     * Conta le richieste Creata inviate dopo l'ultima apertura della Coda dell'account, tutte se non l'ha mai aperta.
     *
     * @param accountId account del Banco
     * @return richieste arrivate e non ancora prese in carico
     */
    long contaArriviDopoAperturaCoda(UUID accountId);

    /**
     * Legge una pagina dell'archivio degli esiti: le sole pratiche Confermate, Rifiutate o Annullate, per data
     * dell'esito con l'identificativo come spareggio. Gli esiti senza data sono i più vecchi: dopo gli altri
     * dal più recente, prima degli altri dal meno recente; un periodo li esclude.
     *
     * @param filtro esito, parole cercate, periodo, OPT escluse e verso dell'ordinamento
     * @param pagina pagina da leggere
     * @return esiti della pagina
     */
    List<EsitoArchiviato> archivioEsiti(FiltroArchivio filtro, Paginazione pagina);

    /**
     * Conta gli esiti dell'archivio che rispettano il filtro, in tutte le pagine, per esito: Confermata, Rifiutata e
     * Annullata, anche a zero.
     */
    Map<StatoRichiesta, Long> contaArchivioPerEsito(FiltroArchivio filtro);

    /**
     * Legge le pratiche Confermate con l'appuntamento nel periodo che l'account eroga oppure ha inviato, in ordine di
     * data e ora dell'accordo con l'identificativo come spareggio.
     *
     * @param accountId erogatore assegnato oppure OPT titolare
     * @param dal primo istante compreso
     * @param al istante escluso, successivo a {@code dal}
     * @return pratiche con l'accordo nel periodo
     */
    List<RichiestaDiMisura> confermateConAppuntamento(UUID accountId, Instant dal, Instant al);
}
