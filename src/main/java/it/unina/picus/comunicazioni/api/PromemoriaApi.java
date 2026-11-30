package it.unina.picus.comunicazioni.api;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Promemoria di rendicontazione riservati al Banco. I destinatari sono account attivi del ruolo
 * previsto per il tipo di invio. Le API rispondono con 401 senza sessione e 403 per ruolo non ammesso.
 */
public interface PromemoriaApi {

    /**
     * {@code POST /api/comunicazioni/promemoria}, protetta con CSRF, risponde con 201 e il riepilogo
     * dell'invio, con tipo, periodo e numero di destinatari. Oggetto e testo sono generati dal server.
     * Il dato richiesto, il periodo e la scadenza ISO sono obbligatori.
     * Dati non validi, una selezione incompatibile o un invio senza destinatari ricevono 400.
     * {@code GET /api/comunicazioni/inviate?genere=promemoria} seleziona i promemoria per tipo,
     * mantenendo gli altri filtri e la paginazione.
     */
    PromemoriaInviato invia(IdentitaAutenticata attore, DatiPromemoria dati);

    /**
     * {@code GET /api/comunicazioni/promemoria/destinatari} risponde con 200 e l'anteprima.
     * La query indica {@code datiRichiesti}, {@code anno}, {@code trimestre} e {@code destinatariTipo},
     * con {@code gruppo} per una selezione manuale. SENZA_SCHEDA e SENZA_CONTEGGI escludono gli
     * account che hanno rendicontato per il tipo e il periodo richiesti. Uno zero inviato vale come dato.
     */
    List<Destinatario> destinatari(IdentitaAutenticata attore, DatiRichiesti datiRichiesti,
                                   int anno, int trimestre, Selezione destinatariTipo, List<UUID> gruppo);

    enum TipoComunicazione { LIBERA, PROMEMORIA_SCHEDE, PROMEMORIA_CONTEGGI }

    enum DatiRichiesti { SCHEDE, CONTEGGI }

    enum Selezione {
        TUTTI_GLI_OPERATORI, SENZA_SCHEDA, GRUPPO_OPERATORI,
        TUTTE_LE_OPT, SENZA_CONTEGGI, GRUPPO_OPT
    }

    record DatiPromemoria(DatiRichiesti datiRichiesti, int anno, int trimestre, LocalDate scadenza,
                          Selezione destinatariTipo, List<UUID> gruppo) {}

    record Destinatario(UUID id, String nome) {}

    record Periodo(int anno, int trimestre) {}

    record PromemoriaInviato(UUID id, String titolo, Instant inviataIl, Selezione destinatariTipo,
                              int destinatari, TipoComunicazione tipo, Periodo periodo, LocalDate scadenza) {}
}
