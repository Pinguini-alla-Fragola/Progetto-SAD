package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.Candidato;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Capacità del Banco per coordinare le richieste e registrarne l'esito. */
public interface CoordinamentoRichiesteApi {
    /**
     * Comandi che l'attore può eseguire ora sulla pratica, con il motivo per cui uno ammesso dallo stato non è ancora
     * possibile: il browser li mostra senza ricostruire le regole del ciclo di vita.
     *
     * @param attore identità verificata della sessione
     * @param richiestaId identificativo della richiesta
     * @return stato, etichetta, tappa e comandi
     * @throws SecurityException se l'attore non può consultare la richiesta
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     */
    ComandiPratica comandi(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Comandi della pratica per l'attore.
     *
     * @param stato stato corrente
     * @param etichettaStato nome dello stato mostrato all'utente
     * @param esito se la pratica è conclusa
     * @param tappa tappa raggiunta, da 0 a 3; {@code null} se non è nota
     * @param azioni comandi che l'attore può eseguire, nell'ordine di {@link AzioneRichiesta}
     * @param bloccoInterpelloADistanza perché il Centro PICUS a distanza non si può ancora interpellare; {@code null}
     *                                  se si può o se l'attore non interpella
     */
    record ComandiPratica(StatoRichiesta stato, String etichettaStato, boolean esito, Integer tappa,
            List<Comando> azioni, String bloccoInterpelloADistanza) {

        /** Copia immutabile dei comandi. */
        public ComandiPratica {
            azioni = List.copyOf(azioni);
        }
    }

    /**
     * Comando ammesso dallo stato e consentito all'attore.
     *
     * @param azione comando
     * @param motivoBlocco perché il comando non è ancora possibile, da mostrare accanto al pulsante; {@code null} se
     *                     è possibile
     */
    record Comando(AzioneRichiesta azione, String motivoBlocco) {}

    /**
     * Consulta il contatto della pratica dal perimetro autorizzato del Banco.
     * @param attore identità corrente del Banco
     * @param richiestaId pratica a cui deve appartenere il contatto
     * @param contattoId contatto da leggere
     * @return contatto e relativo esito
     */
    ContattoDisponibilita consultaContattoBanco(IdentitaAutenticata attore, UUID richiestaId, UUID contattoId);
    /**
     * Registra la presa in carico esplicita del Banco per una richiesta Creata.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param richiestaId identificativo della richiesta in coda
     * @return richiesta passata a Presa in carico
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la pratica non esiste
     * @throws IllegalStateException se la richiesta non è Creata
     */
    RichiestaSintesi prendiInCarico(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Presenta le opzioni compatibili di una richiesta Presa in carico, o Creata in sola lettura: prima della presa
     * in carico il Banco le consulta senza poterle interpellare. Ordina prima per
     * prossimità, poi a pari prossimità per precedenza degli operatori del Banco sulle OPT e
     * infine per minor carico. Il Centro PICUS a distanza è l'alternativa alle opzioni locali
     * quando la misura lo consente. Gli erogatori a cui il Banco ha ritirato un contatto della
     * pratica non sono più candidati.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param richiestaId identificativo della pratica in lavorazione
     * @return candidati ordinati, eventualmente nessuno
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la pratica non esiste
     * @throws IllegalStateException se lo stato non consente la ricerca
     */
    List<Candidato> cercaErogatoriOrdinati(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Registra un contatto di disponibilità e fa avvisare il solo account interpellato.
     * La richiesta resta Presa in carico e può avere al più un contatto in attesa di risposta.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param richiestaId identificativo della pratica
     * @param erogatoreId account dell'erogatore scelto
     * @param ambito opzione compatibile per cui si chiede disponibilità
     * @return contatto creato in attesa, con identificativo proprio
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la pratica non esiste
     * @throws IllegalArgumentException se l'opzione scelta non è compatibile
     * @throws IllegalStateException se la richiesta non è Presa in carico, un contatto è già in attesa,
     *                               il Banco ha ritirato un contatto con lo stesso erogatore
     *                               o l'erogatore non è più abilitato per l'opzione scelta
     */
    ContattoDisponibilita interpellaErogatore(IdentitaAutenticata attore, UUID richiestaId,
            UUID erogatoreId, AmbitoContatto ambito);

    /**
     * Assegna la richiesta Presa in carico all'erogatore che ha risposto positivamente
     * al contatto. Il passaggio a In programmazione registra l'assegnazione nello stesso esito.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param contattoId identificativo del contatto con l'erogatore disponibile
     * @return richiesta passata a In programmazione
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se il contatto non esiste
     * @throws IllegalStateException se la richiesta non è Presa in carico,
     *                               il contatto non attesta disponibilità, l'erogatore non è più abilitato
     *                               o il Banco gli ha ritirato un contatto della stessa pratica
     */
    RichiestaSintesi assegnaErogatore(IdentitaAutenticata attore, UUID contattoId);

    /**
     * Conferma l'accordo con l'erogatore già assegnato. La richiesta diventa Confermata e i
     * dettagli completi e immutabili diventano consultabili nello stesso esito dalla OPT titolare
     * e dall'erogatore assegnato, oltre che dal Banco.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param richiestaId identificativo della pratica In programmazione
     * @param accordo dettagli concordati per la modalità prescelta
     * @return dettaglio della richiesta confermata
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la pratica non esiste
     * @throws IllegalArgumentException se mancano dettagli o la modalità è incompatibile
     * @throws IllegalStateException se la richiesta non è In programmazione con un erogatore assegnato
     */
    RichiestaDettaglio confermaAccordo(IdentitaAutenticata attore, UUID richiestaId, DettagliAccordo accordo);

    /**
     * Conferma l'accordo solo se pratica e trattativa sono ancora quelle viste da chi conferma: una proposta arrivata
     * dopo la lettura non viene confermata con i dati di quella precedente.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param richiestaId identificativo della pratica In programmazione
     * @param accordo dettagli concordati per la modalità prescelta
     * @param vista stato della pratica e revisione delle proposte viste, se il client le indica
     * @return dettaglio della richiesta confermata
     * @throws ConflittoRichiestaException se la pratica o lo scambio di proposte sono cambiati dopo la lettura, oltre
     *         ai casi di {@link #confermaAccordo(IdentitaAutenticata, UUID, DettagliAccordo)}
     */
    RichiestaDettaglio confermaAccordo(IdentitaAutenticata attore, UUID richiestaId, DettagliAccordo accordo,
            VersioneVista vista);

    /**
     * Registra il rifiuto definitivo deciso dal Banco quando mancano soluzioni praticabili.
     * La OPT titolare vede l'esito Rifiutata con il messaggio «Nessun erogatore disponibile».
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param richiestaId identificativo della pratica
     * @return richiesta passata a Rifiutata
     * @throws SecurityException se l'attore non è il Banco
     * @throws NoSuchElementException se la pratica non esiste
     * @throws IllegalStateException se la richiesta non è Presa in carico o In programmazione
     */
    RichiestaSintesi rifiutaRichiesta(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Registra il rifiuto solo se la pratica è ancora nello stato visto: il rifiuto durante la ricerca e quello della
     * trattativa hanno regole ed esiti diversi.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param richiestaId identificativo della pratica
     * @param vista stato della pratica visto, se il client lo indica
     * @return richiesta passata a Rifiutata
     * @throws ConflittoRichiestaException se la pratica è cambiata dopo la lettura, oltre ai casi di
     *         {@link #rifiutaRichiesta(IdentitaAutenticata, UUID)}
     */
    RichiestaSintesi rifiutaRichiesta(IdentitaAutenticata attore, UUID richiestaId, VersioneVista vista);
}
