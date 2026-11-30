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
     *
     * @param attore identità verificata del Banco
     * @param dati rendicontazione richiesta, periodo, scadenza e selezione dei destinatari
     * @return riepilogo del promemoria registrato
     */
    PromemoriaInviato invia(IdentitaAutenticata attore, DatiPromemoria dati);

    /**
     * {@code GET /api/comunicazioni/promemoria/destinatari} risponde con 200 e l'anteprima.
     * La query indica {@code datiRichiesti}, {@code anno}, {@code trimestre} e {@code destinatariTipo},
     * con {@code gruppo} per una selezione manuale. SENZA_SCHEDA e SENZA_CONTEGGI escludono gli
     * account che hanno rendicontato per il tipo e il periodo richiesti. Uno zero inviato vale come dato.
     *
     * @param attore identità verificata del Banco
     * @param datiRichiesti tipo di rendicontazione richiesto
     * @param anno anno di rendicontazione
     * @param trimestre numero del trimestre da 1 a 4
     * @param destinatariTipo criterio di selezione degli account
     * @param gruppo identificativi degli account scelti per un gruppo manuale
     * @return anteprima degli account destinatari
     */
    List<Destinatario> destinatari(IdentitaAutenticata attore, DatiRichiesti datiRichiesti,
                                   int anno, int trimestre, Selezione destinatariTipo, List<UUID> gruppo);

    /** Tipo della comunicazione registrata. */
    enum TipoComunicazione {
        /** Comunicazione con oggetto e testo inseriti dal Banco. */
        LIBERA,
        /** Promemoria per la scheda trimestrale degli Operatori. */
        PROMEMORIA_SCHEDE,
        /** Promemoria per i conteggi trimestrali delle OPT. */
        PROMEMORIA_CONTEGGI
    }

    /** Rendicontazione richiesta dal promemoria. */
    enum DatiRichiesti {
        /** Schede personali trimestrali degli Operatori. */
        SCHEDE,
        /** Conteggi trimestrali delle OPT. */
        CONTEGGI
    }

    /** Criterio di selezione degli account attivi. */
    enum Selezione {
        /** Tutti gli Operatori attivi. */
        TUTTI_GLI_OPERATORI,
        /** Operatori attivi che non hanno inviato la scheda del periodo. */
        SENZA_SCHEDA,
        /** Operatori attivi scelti dal Banco. */
        GRUPPO_OPERATORI,
        /** Tutte le OPT attive. */
        TUTTE_LE_OPT,
        /** OPT attive che non hanno inviato conteggi per il periodo. */
        SENZA_CONTEGGI,
        /** OPT attive scelte dal Banco. */
        GRUPPO_OPT
    }

    /**
     * Dati per inviare un promemoria trimestrale.
     *
     * @param datiRichiesti tipo di rendicontazione richiesto
     * @param anno anno di rendicontazione
     * @param trimestre numero del trimestre da 1 a 4
     * @param scadenza data entro cui rendicontare
     * @param destinatariTipo criterio di selezione degli account
     * @param gruppo identificativi degli account per un gruppo manuale
     */
    record DatiPromemoria(DatiRichiesti datiRichiesti, int anno, int trimestre, LocalDate scadenza,
                          Selezione destinatariTipo, List<UUID> gruppo) {}

    /**
     * Account mostrato nell’anteprima dei destinatari.
     *
     * @param id identificativo dell’account
     * @param nome nome visualizzato dell’account
     */
    record Destinatario(UUID id, String nome) {}

    /**
     * Riferimento al trimestre di rendicontazione.
     *
     * @param anno anno di rendicontazione
     * @param trimestre numero del trimestre da 1 a 4
     */
    record Periodo(int anno, int trimestre) {}

    /**
     * Riepilogo del promemoria registrato.
     *
     * @param id identificativo della comunicazione
     * @param titolo oggetto generato del promemoria
     * @param inviataIl istante dell’invio
     * @param destinatariTipo criterio di selezione usato
     * @param destinatari numero di account a cui è stato inviato
     * @param tipo tipo di promemoria registrato
     * @param periodo trimestre per cui si chiede la rendicontazione
     * @param scadenza data entro cui rendicontare
     */
    record PromemoriaInviato(UUID id, String titolo, Instant inviataIl, Selezione destinatariTipo,
                              int destinatari, TipoComunicazione tipo, Periodo periodo, LocalDate scadenza) {}
}
