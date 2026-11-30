package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Contratti di lettura delle richieste. L'identità proviene dalla sessione.
 * Le API rispondono con 401 per una sessione assente e 403 per un ruolo non ammesso.
 */
public interface ConsultazioneRichiesteApi {

    /**
     * {@code GET /api/richieste/archivio}, riservata al Banco, risponde con 200 e una pagina.
     * La ricerca facoltativa per {@code testo} considera misura e OPT richiedente.
     * Gli esiti ammessi sono CONFERMATA, RIFIUTATA e ANNULLATA. Le date ISO {@code da} e {@code a}
     * sono inclusive nel fuso Europe/Rome. I filtri temporali selezionano gli esiti con una data registrata.
     * {@code pagina} parte da zero e vale 0 se omessa. {@code dimensione} vale 20 se omessa e ammette
     * valori da 1 a 100. Il totale conta tutti gli esiti filtrati prima della paginazione.
     * I filtri non validi ricevono 400 con indicazione del campo.
     *
     * @param attore identità verificata del Banco
     * @param filtro filtri facoltativi e parametri di paginazione
     * @return pagina degli esiti con il totale filtrato
     */
    PaginaArchivio archivioBanco(IdentitaAutenticata attore, FiltroArchivio filtro);

    /**
     * {@code GET /api/richieste/assegnate} risponde con 200 e le sole richieste assegnate all'account
     * OPT od Operatore autenticato, comprese quelle con esito. L'elenco può essere vuoto.
     *
     * @param attore identità verificata dell’erogatore
     * @return pratiche assegnate all’account, eventualmente nessuna
     */
    List<RichiestaSintesi> elencoAssegnazioni(IdentitaAutenticata attore);

    /**
     * {@code GET /api/contatti-disponibilita/in-attesa/conteggio} risponde con 200.
     * Conta una sola volta ogni contatto ancora in attesa di risposta indirizzato alla OPT o
     * all'Operatore autenticato. La consultazione del contatto, i filtri e la pagina non modificano il totale.
     *
     * @param attore identità verificata dell’erogatore
     * @return conteggio dei contatti in attesa indirizzati all’account
     */
    ConteggioContatti contaInAttesa(IdentitaAutenticata attore);

    /**
     * Filtri e parametri di paginazione facoltativi.
     *
     * @param testo testo da cercare in misura e organizzazione
     * @param esito esito da selezionare
     * @param da data iniziale inclusa
     * @param a data finale inclusa
     * @param pagina indice della pagina a partire da zero
     * @param dimensione numero massimo di elementi per pagina
     */
    record FiltroArchivio(String testo, StatoRichiesta esito, LocalDate da, LocalDate a,
                         Integer pagina, Integer dimensione) {}

    /**
     * Riga di archivio. La data può mancare per gli esiti storici.
     *
     * @param richiesta sintesi della richiesta archiviata
     * @param misura nome della misura richiesta
     * @param organizzazione nome della OPT richiedente
     * @param esito stato finale della richiesta
     * @param dataEsito istante registrato per l’esito, se disponibile
     */
    record RigaArchivio(RichiestaSintesi richiesta, String misura, String organizzazione,
                        StatoRichiesta esito, Instant dataEsito) {}

    /**
     * Pagina degli esiti filtrati.
     *
     * @param elementi esiti nella pagina richiesta
     * @param pagina indice della pagina restituita
     * @param dimensione limite di elementi per pagina
     * @param totale numero complessivo di esiti che rispettano i filtri
     */
    record PaginaArchivio(List<RigaArchivio> elementi, int pagina, int dimensione, long totale) {}

    /**
     * Conteggio dei contatti in attesa dell'account erogatore.
     *
     * @param inAttesa numero di contatti in attesa dell’account autenticato
     */
    record ConteggioContatti(long inAttesa) {}
}
