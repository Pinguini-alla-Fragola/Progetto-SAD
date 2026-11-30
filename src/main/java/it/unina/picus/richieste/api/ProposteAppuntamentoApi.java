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

    /** {@code GET /api/richieste/{id}/proposte} restituisce lo storico al Banco e all'erogatore assegnato. */
    List<PropostaAppuntamento> elenco(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * {@code POST /api/richieste/{id}/proposte} restituisce 201 e la proposta creata.
     * La prima proposta spetta al Banco. Il destinatario della proposta attiva può controproporre.
     * Rimane una sola proposta corrente. Una controproposta sostituisce la corrente e avvisa l'altra parte.
     * La pratica rimane IN_PROGRAMMAZIONE. Modalità, data e ora sono obbligatorie, con luogo per la
     * presenza o link per la distanza quando misura e assegnazione consentono la modalità.
     */
    PropostaAppuntamento proponi(IdentitaAutenticata attore, UUID richiestaId, DatiProposta dati);

    /**
     * {@code POST /api/richieste/{id}/proposte/{propostaId}/assenso} restituisce 200 e la proposta
     * ACCETTATA. Il comando è riservato al destinatario. Una proposta superata riceve 409.
     * L'assenso conserva lo stato IN_PROGRAMMAZIONE della richiesta.
     */
    PropostaAppuntamento daiAssenso(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId);

    /**
     * Variante di {@code POST /api/richieste/{id}/conferma} con {@code propostaId} nel corpo.
     * Il Banco completa il recapito del referente quando l'accordo è in presenza.
     * Restituisce 200 con la pratica CONFERMATA. Una proposta diversa da quella corrente accettata
     * riceve 409. La conferma con i dettagli concordati rimane disponibile.
     */
    RichiestaDettaglio conferma(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId, RecapitoReferente recapito);

    enum Autore { BANCO, EROGATORE }

    enum Modalita { IN_PRESENZA, A_DISTANZA }

    enum Stato { ATTIVA, SOSTITUITA, ACCETTATA }

    /** Proposta con data e ora ISO 8601 e note organizzative facoltative. */
    record DatiProposta(Modalita modalita, Instant dataOra, String luogo, String link, String note) {}

    /** Dati richiesti per confermare una proposta in presenza. */
    record RecapitoReferente(String nomeReferente, String cognomeReferente, String telefonoReferente) {}

    record PropostaAppuntamento(UUID id, Autore autore, Modalita modalita, Instant dataOra, String luogo,
                                String link, String note, Stato stato, Instant creataIl) {}
}
