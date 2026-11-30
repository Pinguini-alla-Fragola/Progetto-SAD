package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Scambio di proposte tra Banco ed erogatore assegnato, dalla prima proposta del Banco
 * alla conferma finale riservata al Banco. La OPT richiedente non partecipa allo scambio.
 *
 * <p>Finché la pratica è in programmazione, al massimo una proposta è corrente, attiva o
 * accettata. Quando la pratica viene annullata prima della conferma, la proposta corrente passa
 * a {@link Stato#CHIUSA}. Con la conferma, la proposta usata passa a {@link Stato#CONFERMATA}.
 * Se il Banco conferma fornendo direttamente i dettagli dell'accordo, l'eventuale proposta
 * corrente passa a {@link Stato#CHIUSA}. Gli esiti dello storico restano consultabili,
 * anche se la pratica viene annullata dopo la conferma.</p>
 */
public interface ProposteAppuntamentoApi {

    /**
     * Restituisce lo storico delle proposte al Banco e all'erogatore assegnato.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @return storico delle proposte per la richiesta
     * @throws SecurityException se l'attore non è il Banco o l'erogatore assegnato
     * @throws NoSuchElementException se la richiesta non esiste
     */
    List<PropostaAppuntamento> elenco(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Registra una proposta in una pratica in programmazione. La prima proposta spetta al Banco.
     * Il destinatario della proposta attiva può controproporre. Dopo l'assenso, entrambe le parti
     * possono proporre nuovi dettagli fino alla conferma. La proposta precedente passa a
     * {@link Stato#SOSTITUITA} e l'altra parte riceve un avviso.
     *
     * <p>Modalità e istante futuro sono obbligatori, con luogo per la presenza o URI assoluto
     * con schema HTTP o HTTPS e host per la distanza. La modalità deve essere compatibile
     * con la misura e l'assegnazione. Le note possono contenere preferenze organizzative.</p>
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param dati modalità, data e dettagli dell’appuntamento proposto
     * @return proposta attiva appena registrata
     * @throws SecurityException se l'attore non è autorizzato a presentare la proposta
     * @throws NoSuchElementException se la richiesta non esiste
     * @throws IllegalArgumentException se modalità, data, luogo o collegamento non sono validi
     * @throws IllegalStateException se la richiesta non è in programmazione
     */
    PropostaAppuntamento proponi(IdentitaAutenticata attore, UUID richiestaId, DatiProposta dati);

    /**
     * Registra l'assenso del destinatario alla proposta corrente attiva.
     * La richiesta resta in programmazione.
     *
     * @param attore identità verificata del destinatario della proposta
     * @param richiestaId identificativo della richiesta
     * @param propostaId identificativo della proposta
     * @return proposta nello stato ACCETTATA
     * @throws SecurityException se l'attore non è il destinatario della proposta
     * @throws NoSuchElementException se la richiesta non esiste o la proposta non le appartiene
     * @throws IllegalStateException se la richiesta non è in programmazione o la proposta non è quella corrente attiva
     */
    PropostaAppuntamento daiAssenso(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId);

    /**
     * Conferma la pratica usando la proposta corrente accettata. Il Banco completa il recapito
     * del referente per un accordo in presenza. La conferma diretta con i dettagli concordati
     * rimane disponibile tramite {@link RichiesteApi}.
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @param propostaId identificativo della proposta corrente accettata
     * @param recapito recapito richiesto per un accordo in presenza
     * @return dettaglio della richiesta confermata
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la richiesta non esiste o la proposta non le appartiene
     * @throws IllegalArgumentException se il recapito richiesto è assente o non valido
     * @throws IllegalStateException se la richiesta non è in programmazione o la proposta non è quella corrente accettata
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
        /** Proposta corrente a cui il destinatario ha dato l’assenso. */
        ACCETTATA,
        /** Proposta usata dal Banco per confermare la pratica. */
        CONFERMATA,
        /** Proposta rimasta senza seguito alla conclusione della programmazione. */
        CHIUSA
    }

    /**
     * Proposta con istante futuro e note organizzative facoltative.
     *
     * @param modalita modalità di erogazione proposta
     * @param dataOra istante proposto per l’appuntamento
     * @param luogo luogo per un appuntamento in presenza
     * @param link URI assoluto del collegamento per un appuntamento a distanza
     * @param note eventuali preferenze organizzative
     */
    record DatiProposta(Modalita modalita, Instant dataOra, String luogo, URI link, String note) {}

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
                                URI link, String note, Stato stato, Instant creataIl) {}
}
