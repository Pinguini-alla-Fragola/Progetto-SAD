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
     */
    RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio);

    /**
     * {@code GET /api/richieste/{id}} aggiunge {@code personeNucleo} al dettaglio esistente.
     * Banco e OPT titolare vedono il conteggio quando presente. Il valore è nullo per i dati storici
     * o quando l'attore può vedere il dettaglio come erogatore senza accedere ai dati della OPT titolare.
     */
    Dettaglio consultaRichiesta(IdentitaAutenticata attore, UUID richiestaId);

    record DatiInvio(long misuraId, TipoDestinatario tipoDestinatario, String comuneCodice,
                     String description, Integer personeNucleo) {}

    record Dettaglio(RichiestaSintesi richiesta, UUID titolareId, TipoDestinatario tipoDestinatario,
                     String comuneCodice, String description, UUID erogatoreAssegnatoId, DettagliAccordo accordo,
                     Integer personeNucleo) {}
}
