package it.unina.picus.richieste.api;

import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Tipi condivisi del ciclo delle richieste, dei contatti di disponibilità e degli accordi. Non è un
 * servizio: i casi d'uso sono nei contratti implementati dal modulo, {@link InvioRichiesteApi},
 * {@link ConsultazioneRichiesteApi},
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
     * @param etichettaStato nome dello stato mostrato all'utente, lo stesso in pagine, elenchi e ricerca
     * @param esito se la pratica è conclusa (Confermata, Rifiutata o Annullata) e uscita dalla coda del Banco
     * @param tappa tappa della barra di avanzamento a cui la pratica è arrivata, da 0 (Creata) a 3 (Confermata),
     *              anche se chiusa senza appuntamento; {@code null} se non è nota
     */
    public record RichiestaSintesi(
        UUID id, Instant inviataIl, long misuraId, String nomeMisura, StatoRichiesta stato, String etichettaStato,
        boolean esito, Integer tappa) {}

    /** La consultazione per ID distingue la pratica dalla sola richiesta di disponibilità. */
    public sealed interface DettaglioConsultabile permits RichiestaDettaglio, DettaglioPerDisponibilita {}

    /**
     * Dati minimi per valutare la disponibilità prima dell'assegnazione (QS-01A).
     * @param richiestaId pratica per cui è stato interpellato l'account
     * @param misuraId identificativo della misura
     * @param nomeMisura nome della misura al momento del contatto
     * @param tipoDestinatario persona o nucleo
     * @param comuneCodice codice del comune del bisogno
     */
    public record DettaglioPerDisponibilita(UUID richiestaId, long misuraId, String nomeMisura,
            TipoDestinatario tipoDestinatario, String comuneCodice) implements DettaglioConsultabile {}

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
        Instant esitoIl) implements DettaglioConsultabile {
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
     * @param erogatore erogatore e opzione compatibile con la richiesta
     * @param caricoAppuntamenti appuntamenti confermati con inizio uguale o successivo alla lettura
     * @param praticheDaFissare pratiche assegnate in programmazione, escluse dall'ordinamento
     * @param caricoMinore minimo a pari merito nel gruppo completo, solo se esiste un carico superiore
     * @param ricalcoloTraMs attesa comune alla lista fino al primo inizio superato, in millisecondi.
     *        Vale {@code null} se nessun candidato ha appuntamenti da iniziare
     */
    public record Candidato(ErogatoreCandidato erogatore, int caricoAppuntamenti, int praticheDaFissare,
            boolean caricoMinore, Long ricalcoloTraMs) {
        /**
         * Mantiene il costruttore delle proiezioni che conoscono solo i confermati.
         *
         * @param erogatore erogatore e opzione compatibile con la richiesta
         * @param caricoAppuntamenti numero di appuntamenti confermati da iniziare
         */
        public Candidato(ErogatoreCandidato erogatore, int caricoAppuntamenti) {
            this(erogatore, caricoAppuntamenti, 0, false, null);
        }
    }

    /**
     * Erogatore compatibile con misura e comune della richiesta, nei termini di questo modulo: un cambiamento ai tipi
     * del Catalogo non cambia il JSON dei candidati.
     *
     * @param accountId account dell'erogatore
     * @param nomeVisualizzato denominazione mostrata al Banco
     * @param tipo OPT, operatore interno o operatore esterno del Banco
     * @param comuneCodice comune dell'erogatore che lo rende compatibile: quello della richiesta, se l'erogatore ci
     *                     lavora, altrimenti un suo comune confinante
     * @param ambito relazione territoriale o opzione di erogazione a distanza
     * @param altriComuni altri comuni di lavoro dell'operatore nella richiesta o nei comuni confinanti, vuoto per le
     *                    OPT e per l'erogazione a distanza
     */
    public record ErogatoreCandidato(UUID accountId, String nomeVisualizzato, TipoErogatore tipo, String comuneCodice,
            AmbitoContatto ambito, List<String> altriComuni) {

        /** Crea una copia immutabile degli altri comuni di lavoro. */
        public ErogatoreCandidato {
            altriComuni = List.copyOf(altriComuni);
        }

        /**
         * Candidato che lavora in un solo comune del territorio.
         *
         * @param accountId account dell'erogatore
         * @param nomeVisualizzato denominazione mostrata al Banco
         * @param tipo OPT, operatore interno o operatore esterno del Banco
         * @param comuneCodice comune dell'erogatore che lo rende compatibile
         * @param ambito relazione territoriale o opzione di erogazione a distanza
         */
        public ErogatoreCandidato(UUID accountId, String nomeVisualizzato, TipoErogatore tipo, String comuneCodice,
                AmbitoContatto ambito) {
            this(accountId, nomeVisualizzato, tipo, comuneCodice, ambito, List.of());
        }
    }

    /**
     * Contatto con un singolo erogatore e relativo esito.
     *
     * @param id identificativo specifico del contatto
     * @param richiestaId richiesta per cui si valuta la disponibilità
     * @param erogatoreId account interpellato
     * @param ambito opzione per cui è stato interpellato
     * @param esito esito del contatto, distinto dallo stato della richiesta
     * @param inviatoIl istante in cui il contatto è stato inviato all'erogatore
     */
    public record ContattoDisponibilita(
        UUID id, UUID richiestaId, UUID erogatoreId, AmbitoContatto ambito, EsitoContatto esito, Instant inviatoIl) {}

    /**
     * Proiezione minima della richiesta per verificare la disponibilità.
     *
     * @param contatto contatto ricevuto dall'account interpellato
     * @param misuraId riferimento alla misura
     * @param nomeMisura denominazione della misura
     * @param tipoDestinatario persona o nucleo
     * @param comuneCodice comune della richiesta
     * @param rispondibile contatto in attesa su una richiesta ancora in presa in carico
     * @param assegnato la richiesta è assegnata all'account che ha ricevuto il contatto
     */
    public record DettaglioContatto(
        ContattoDisponibilita contatto,
        long misuraId,
        String nomeMisura,
        TipoDestinatario tipoDestinatario,
        String comuneCodice,
        boolean rispondibile,
        boolean assegnato) {}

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

    /**
     * Opzione per cui un erogatore è interpellato e poi assegnato. I nomi sono i codici salvati nelle tabelle delle
     * richieste e dei contatti: restano gli stessi anche se il Catalogo rinomina le proprie opzioni.
     */
    public enum AmbitoContatto {
        /** Erogatore nello stesso comune della richiesta. */
        STESSO_COMUNE,
        /** Erogatore in un comune confinante. */
        COMUNE_LIMITROFO,
        /** Centro PICUS in modalità a distanza. */
        CENTRO_PICUS_A_DISTANZA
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
