package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.util.UUID;

/** Estensione del contratto di invio e dettaglio per il numero di persone del nucleo interessate dalla misura. */
public interface InvioRichiesteNucleoApi {

    /**
     * {@code POST /api/richieste}, riservata alla OPT con sessione e CSRF.
     * I campi e il 201 dell'invio esistente si conservano. Si aggiunge {@code personeNucleo},
     * facoltativo per NUCLEO e intero maggiore o uguale a 1 se valorizzato.
     * Un valore per PERSONA o un conteggio non valido produce 400 su {@code personeNucleo}.
     * I ritenti con la stessa {@code Idempotency-Key} confrontano anche il conteggio.
     *
     * @param attore identità verificata della OPT
     * @param dati dati della richiesta con l’eventuale conteggio del nucleo
     * @param riferimentoInvio chiave di idempotenza dell’invio, se fornita
     * @return sintesi della richiesta registrata
     */
    RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio);

    /**
     * {@code GET /api/richieste/{id}} aggiunge {@code personeNucleo} al dettaglio esistente.
     * Banco e OPT titolare vedono il conteggio quando presente. Il valore è nullo per i dati storici
     * o quando l'attore può vedere il dettaglio come erogatore senza accedere ai dati della OPT titolare.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @return dettaglio con il conteggio visibile all’attore
     */
    Dettaglio consultaRichiesta(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Dati di una nuova richiesta della OPT.
     *
     * @param misuraId identificativo della misura richiesta
     * @param tipoDestinatario persona o nucleo familiare
     * @param comuneCodice codice del comune della richiesta
     * @param description descrizione facoltativa del bisogno
     * @param personeNucleo conteggio facoltativo delle persone interessate dalla misura
     */
    record DatiInvio(long misuraId, TipoDestinatario tipoDestinatario, String comuneCodice,
                     String description, Integer personeNucleo) {}

    /**
     * Dettaglio della richiesta secondo i permessi dell’attore.
     *
     * @param richiesta sintesi della richiesta
     * @param titolareId account della OPT richiedente, quando visibile
     * @param tipoDestinatario persona o nucleo familiare
     * @param comuneCodice codice del comune della richiesta
     * @param description descrizione della richiesta, quando visibile
     * @param erogatoreAssegnatoId identificativo dell’erogatore assegnato, se presente
     * @param accordo dettagli dell’accordo registrato, se presente
     * @param personeNucleo conteggio del nucleo, se registrato e visibile
     */
    record Dettaglio(RichiestaSintesi richiesta, UUID titolareId, TipoDestinatario tipoDestinatario,
                     String comuneCodice, String description, UUID erogatoreAssegnatoId, DettagliAccordo accordo,
                     Integer personeNucleo) {}
}
