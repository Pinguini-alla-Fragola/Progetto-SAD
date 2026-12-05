package it.unina.picus.richieste.api;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.catalogo.api.CatalogoApi.ErogatoreCompatibile;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/**
 * Tipi condivisi del ciclo delle richieste, dei contatti di disponibilità e degli accordi. Non è un
 * servizio: i casi d'uso sono nei contratti implementati dal modulo, {@link InvioRichiesteApi},
 * {@link CoordinamentoRichiesteApi} e {@link AnnullamentoRevocaErogatoreApi}.
 *
 * <p>Ogni operazione riceve l'identità verificata dal server e controlla il ruolo e il legame
 * dell'attore con la pratica. Il modulo verifica stato e permessi prima di scrivere. Una
 * transizione aggiorna atomicamente lo stato e i dati a cui è legata, anche con comandi concorrenti.
 * I dinieghi e i dati non validi lasciano invariata la pratica.</p>
 *
 * @see StatoRichiesta
 */
public final class RichiesteApi {

    private RichiesteApi() {
    }

    /**
     * Dati ammessi dal modulo di invio. L'ingresso web deve rifiutare campi identificativi
     * aggiuntivi senza riportarne i valori nelle risposte, nella persistenza o nei log.
     *
     * @param misuraId identificativo della misura attiva
     * @param tipoDestinatario distingue una persona da un nucleo
     * @param comuneCodice codice del comune della richiesta
     * @param description testo semplice senza identificativi degli assistiti, oppure {@code null}
     * @param personeNucleo numero facoltativo di persone del nucleo a cui serve la misura, intero non inferiore
     *                      a 1; {@code null} se non indicato, e sempre per una persona
     */
    public record DatiInvio(long misuraId, TipoDestinatario tipoDestinatario, String comuneCodice,
                     String description, Integer personeNucleo) {
        /**
         * Dati di invio senza conteggio del nucleo.
         *
         * @param misuraId identificativo della misura attiva
         * @param tipoDestinatario distingue una persona da un nucleo
         * @param comuneCodice codice del comune della richiesta
         * @param description eventuale descrizione del bisogno
         */
        public DatiInvio(long misuraId, TipoDestinatario tipoDestinatario, String comuneCodice, String description) {
            this(misuraId, tipoDestinatario, comuneCodice, description, null);
        }

        /**
         * Stessi dati con un altro codice del comune, per esempio nella forma del catalogo.
         *
         * @param codice codice del comune
         * @return dati di invio con il solo comune sostituito
         */
        public DatiInvio conComune(String codice) {
            return new DatiInvio(misuraId, tipoDestinatario, codice, description, personeNucleo);
        }

        /**
         * Stessi dati con un'altra descrizione, per esempio quella con i dati personali oscurati (#257).
         *
         * @param testo descrizione da registrare
         * @return dati di invio con la sola descrizione sostituita
         */
        public DatiInvio conDescrizione(String testo) {
            return new DatiInvio(misuraId, tipoDestinatario, comuneCodice, testo, personeNucleo);
        }
    }

    /**
     * Riga della coda o degli elenchi delle richieste.
     *
     * @param id identificativo della richiesta assegnato dal sistema
     * @param inviataIl istante di invio
     * @param misuraId riferimento stabile alla misura
     * @param nomeMisura denominazione della misura
     * @param stato stato corrente della richiesta
     */
    public record RichiestaSintesi(
        UUID id, Instant inviataIl, long misuraId, String nomeMisura, StatoRichiesta stato) {}

    /**
     * Dati della pratica visibili al Banco, alla OPT titolare o all'erogatore assegnato.
     *
     * @param richiesta dati di sintesi
     * @param titolareId account della OPT che ha inviato la richiesta, visibile a titolare e Banco,
     *                   oppure {@code null} quando la consultazione è dell'erogatore
     * @param tipoDestinatario persona o nucleo
     * @param comuneCodice comune del bisogno
     * @param description descrizione riservata a titolare e Banco, oppure {@code null} se assente o riservata
     * @param erogatoreAssegnatoId account assegnato, oppure {@code null} prima dell'assegnazione
     * @param accordo dettagli della conferma, se acquisiti, anche dopo annullamento, altrimenti {@code null}
     * @param motivoAnnullamento motivo indicato all'annullamento, visibile a titolare e Banco, altrimenti {@code null}
     * @param statoPrimaAnnullamento stato da cui la pratica è stata annullata, oppure {@code null} se non è annullata
     *                               o se l'annullamento è precedente alla registrazione di questo dato
     * @param personeNucleo numero di persone del nucleo a cui serve la misura, visibile a titolare e Banco, oppure
     *                      {@code null} se non indicato, per una persona o quando la consultazione è dell'erogatore
     * @param esitoIl istante in cui la pratica è stata confermata, rifiutata o annullata, letto dallo storico
     *                dei cambi di stato; {@code null} se la pratica è aperta o l'esito precede lo storico
     */
    public record RichiestaDettaglio(
        RichiestaSintesi richiesta,
        UUID titolareId,
        TipoDestinatario tipoDestinatario,
        String comuneCodice,
        String description,
        UUID erogatoreAssegnatoId,
        DettagliAccordo accordo,
        String motivoAnnullamento,
        StatoRichiesta statoPrimaAnnullamento,
        Integer personeNucleo,
        Instant esitoIl) {
        /**
         * Dettaglio di una pratica senza annullamento né conteggio del nucleo.
         *
         * @param richiesta dati di sintesi
         * @param titolareId account della OPT richiedente, quando visibile
         * @param tipoDestinatario persona o nucleo
         * @param comuneCodice comune del bisogno
         * @param description eventuale descrizione visibile all'attore
         * @param erogatoreAssegnatoId eventuale account assegnato
         * @param accordo eventuali dettagli della conferma
         */
        public RichiestaDettaglio(RichiestaSintesi richiesta, UUID titolareId, TipoDestinatario tipoDestinatario,
                                  String comuneCodice, String description, UUID erogatoreAssegnatoId,
                                  DettagliAccordo accordo) {
            this(richiesta, titolareId, tipoDestinatario, comuneCodice, description, erogatoreAssegnatoId, accordo,
                    null, null, null, null);
        }
    }

    /**
     * Candidato presentato al Banco per una specifica opzione compatibile.
     *
     * @param erogatore opzione compatibile restituita da Catalogo
     * @param caricoAppuntamenti conteggio degli appuntamenti assegnati usato per l'ordinamento
     */
    public record Candidato(ErogatoreCompatibile erogatore, int caricoAppuntamenti) {}

    /**
     * Contatto con un singolo erogatore e relativo esito.
     *
     * @param id identificativo specifico del contatto
     * @param richiestaId richiesta per cui si valuta la disponibilità
     * @param erogatoreId account interpellato
     * @param ambito opzione per cui è stato interpellato
     * @param esito esito del contatto, distinto dallo stato della richiesta
     */
    public record ContattoDisponibilita(
        UUID id, UUID richiestaId, UUID erogatoreId, AmbitoErogazione ambito, EsitoContatto esito) {}

    /**
     * Proiezione minima della richiesta per verificare la disponibilità.
     *
     * @param contatto contatto ricevuto dall'account interpellato
     * @param misuraId riferimento alla misura
     * @param nomeMisura denominazione della misura
     * @param tipoDestinatario persona o nucleo
     * @param comuneCodice comune della richiesta
     * @param rispondibile contatto in attesa su una richiesta ancora in presa in carico
     */
    public record DettaglioContatto(
        ContattoDisponibilita contatto,
        long misuraId,
        String nomeMisura,
        TipoDestinatario tipoDestinatario,
        String comuneCodice,
        boolean rispondibile) {}

    /** Dettagli dell'accordo organizzati per modalità di erogazione. */
    public sealed interface DettagliAccordo permits AccordoInPresenza, AccordoADistanza {}

    /**
     * Accordo per un appuntamento in presenza. Nome, cognome e telefono sono i soli dati del
     * referente mostrati alla OPT titolare per l'appuntamento.
     *
     * @param dataOra istante concordato
     * @param luogo luogo dell'appuntamento
     * @param nomeReferente nome del referente
     * @param cognomeReferente cognome del referente
     * @param telefonoReferente recapito telefonico del referente
     */
    public record AccordoInPresenza(
        Instant dataOra, String luogo, String nomeReferente, String cognomeReferente, String telefonoReferente)
        implements DettagliAccordo {}

    /**
     * Accordo per un appuntamento a distanza.
     *
     * @param dataOra istante concordato
     * @param link collegamento per l'appuntamento
     */
    public record AccordoADistanza(Instant dataOra, URI link) implements DettagliAccordo {}

    /** Stati funzionali dell'unico ciclo della richiesta. */
    public enum StatoRichiesta {
        /** Ricevuta e in attesa della presa in carico del Banco. */
        CREATA,
        /** In lavorazione e in ricerca di un erogatore disponibile. */
        PRESA_IN_CARICO,
        /** Erogatore assegnato e dettagli in via di definizione. */
        IN_PROGRAMMAZIONE,
        /** Accordo confermato dal Banco. */
        CONFERMATA,
        /** Ricerca chiusa dal Banco per assenza di soluzioni praticabili. */
        RIFIUTATA,
        /** Richiesta chiusa da un account coinvolto e autorizzato. */
        ANNULLATA
    }

    /**
     * Comandi che cambiano lo stato della pratica. Ognuno è ammesso solo in alcuni stati e solo
     * per alcuni attori; la vista mostra i comandi che superano entrambe le regole.
     *
     * <p>La risposta a un contatto di disponibilità non compare: riguarda il contatto e il suo
     * destinatario, non i soggetti della pratica.
     */
    public enum AzioneRichiesta {
        /** Presa in carico esplicita del Banco. */
        PRENDI_IN_CARICO,
        /** Contatto di un erogatore compatibile durante la ricerca. */
        INTERPELLA,
        /** Ritiro del contatto ancora in attesa di risposta, senza cambiare lo stato della pratica. */
        RITIRA_CONTATTO,
        /** Assegnazione all'erogatore che ha dato disponibilità. */
        ASSEGNA,
        /** Conferma dell'accordo con l'erogatore assegnato. */
        CONFERMA,
        /** Rifiuto definitivo per assenza di soluzioni praticabili. */
        RIFIUTA,
        /** Annullamento da parte di un account coinvolto. */
        ANNULLA
    }

    /** Tipo di destinatario della misura, senza identificativi personali. */
    public enum TipoDestinatario {
        /** Singola persona. */
        PERSONA,
        /** Nucleo familiare. */
        NUCLEO
    }

    /** Esiti del contatto di disponibilità. */
    public enum EsitoContatto {
        /** Il contatto è stato inviato e nessuna risposta è stata acquisita. */
        IN_ATTESA,
        /** L'erogatore ha dato disponibilità. */
        DISPONIBILE,
        /** L'erogatore ha declinato il contatto. */
        NON_DISPONIBILE,
        /** Il Banco ha ritirato il contatto prima della risposta, oppure la richiesta è stata annullata. */
        RITIRATO
    }
}
