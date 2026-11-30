package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Proposte di appuntamento tra Banco ed erogatore assegnato. Le scritture richiedono CSRF.
 * I dinieghi sono 401 senza sessione, 403 per un attore non ammesso e 404 per una pratica assente.
 * I dati non validi danno 400 e un conflitto di stato dà 409.
 */
public interface ProposteAppuntamentoApi {

    /**
     * {@code GET /api/richieste/{id}/proposte} restituisce lo storico al Banco e all'erogatore assegnato.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @return storico delle proposte per la richiesta
     */
    List<PropostaAppuntamento> elenco(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * {@code POST /api/richieste/{id}/proposte} restituisce 201 e la proposta creata.
     * La prima proposta spetta al Banco. Il destinatario della proposta attiva può controproporre.
     * Rimane una sola proposta corrente. Una controproposta sostituisce la corrente e avvisa l'altra parte.
     * La pratica rimane IN_PROGRAMMAZIONE. Modalità, data e ora sono obbligatorie, con luogo per la
     * presenza o link per la distanza quando misura e assegnazione consentono la modalità.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param dati modalità, data e dettagli dell’appuntamento proposto
     * @return proposta attiva appena registrata
     */
    PropostaAppuntamento proponi(IdentitaAutenticata attore, UUID richiestaId, DatiProposta dati);

    /**
     * {@code POST /api/richieste/{id}/proposte/{propostaId}/assenso} restituisce 200 e la proposta
     * ACCETTATA. Il comando è riservato al destinatario. Una proposta superata riceve 409.
     * L'assenso conserva lo stato IN_PROGRAMMAZIONE della richiesta.
     *
     * @param attore identità verificata del destinatario della proposta
     * @param richiestaId identificativo della richiesta
     * @param propostaId identificativo della proposta
     * @return proposta nello stato ACCETTATA
     */
    PropostaAppuntamento daiAssenso(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId);

    /**
     * Variante di {@code POST /api/richieste/{id}/conferma} con {@code propostaId} nel corpo.
     * Il Banco completa il recapito del referente quando l'accordo è in presenza.
     * Restituisce 200 con la pratica CONFERMATA. Una proposta diversa da quella corrente accettata
     * riceve 409. La conferma con i dettagli concordati rimane disponibile.
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @param propostaId identificativo della proposta corrente accettata
     * @param recapito recapito richiesto per un accordo in presenza
     * @return dettaglio della richiesta confermata
     */
    RichiestaDettaglio conferma(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId, RecapitoReferente recapito);

    /** Parte che ha presentato la proposta. */
    enum Autore {
        /** Banco di coordinamento. */
        BANCO,
        /** OPT o Operatore assegnato alla richiesta. */
        EROGATORE
    }

    /** Modalità dell’appuntamento proposto. */
    enum Modalita {
        /** Appuntamento in un luogo fisico. */
        IN_PRESENZA,
        /** Appuntamento accessibile tramite link. */
        A_DISTANZA
    }

    /** Stato della proposta nello storico della richiesta. */
    enum Stato {
        /** Proposta corrente in attesa di una risposta. */
        ATTIVA,
        /** Proposta superata da una nuova proposta. */
        SOSTITUITA,
        /** Proposta a cui il destinatario ha dato l’assenso. */
        ACCETTATA
    }

    /**
     * Proposta con data e ora ISO 8601 e note organizzative facoltative.
     *
     * @param modalita modalità di erogazione proposta
     * @param dataOra istante proposto per l’appuntamento
     * @param luogo luogo per un appuntamento in presenza
     * @param link collegamento per un appuntamento a distanza
     * @param note eventuali preferenze organizzative
     */
    record DatiProposta(Modalita modalita, Instant dataOra, String luogo, String link, String note) {}

    /**
     * Dati richiesti per confermare una proposta in presenza.
     *
     * @param nomeReferente nome del referente all’appuntamento
     * @param cognomeReferente cognome del referente all’appuntamento
     * @param telefonoReferente recapito telefonico del referente
     */
    record RecapitoReferente(String nomeReferente, String cognomeReferente, String telefonoReferente) {}

    /**
     * Proposta registrata nella pratica.
     *
     * @param id identificativo della proposta
     * @param autore parte che ha presentato la proposta
     * @param modalita modalità proposta
     * @param dataOra istante proposto per l’appuntamento
     * @param luogo luogo per la presenza
     * @param link collegamento per la distanza
     * @param note preferenze organizzative, se indicate
     * @param stato stato della proposta nello storico
     * @param creataIl istante di registrazione della proposta
     */
    record PropostaAppuntamento(UUID id, Autore autore, Modalita modalita, Instant dataOra, String luogo,
                                String link, String note, Stato stato, Instant creataIl) {}
}
