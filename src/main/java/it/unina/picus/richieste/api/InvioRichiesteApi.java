package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Capacità di invio e consultazione della richiesta, indipendente dai comandi di coordinamento.
 * I tipi scambiati sono in {@link RichiesteApi}.
 */
public interface InvioRichiesteApi {
    /**
     * Registra una richiesta della OPT autenticata. Il modulo attribuisce ID, data, titolare
     * e stato iniziale {@link RichiesteApi.StatoRichiesta#CREATA}. Nella descrizione salvata i dati personali
     * sono sostituiti da segnaposto numerati per categoria, per esempio {@code [Persona 1]} (#257). Un ritento
     * dello stesso invio della stessa OPT con uguale riferimento e dati restituisce la richiesta già registrata; la
     * descrizione si confronta prima della sostituzione, quindi due testi diversi restano dati diversi.
     *
     * <p>Il numero di persone del nucleo ({@code personeNucleo}, #256) è facoltativo e ammesso solo per un nucleo,
     * come intero non inferiore a 1; fa parte dei dati confrontati per riconoscere un ritento.</p>
     *
     * @param attore identità verificata della OPT richiedente
     * @param dati misura, destinatario, comune ed eventuale descrizione
     * @param riferimentoInvio identificativo del tentativo logico, oppure {@code null}
     *                        se il chiamante non richiede il riconoscimento dei ritenti
     * @return richiesta presente negli elenchi della OPT e del Banco
     * @throws SecurityException se l'attore non è una OPT autorizzata
     * @throws IllegalArgumentException se i dati sono incompleti, la misura non è richiedibile, il comune è
     *                                  sconosciuto o il numero di persone non è ammesso
     * @throws IllegalStateException se il riferimento di invio della OPT è già associato a dati diversi
     * @throws RichiestaNonRegistrataException se i dati personali della descrizione non possono essere sostituiti con
     *                                         segnaposto e nessuna richiesta della OPT ha lo stesso riferimento di
     *                                         invio, oppure se il riferimento è già stato chiuso da questo rifiuto:
     *                                         la richiesta non viene creata e il riferimento non ne creerà una
     * @throws OscuramentoNonDisponibileException se la descrizione non può essere oscurata ma il riferimento di invio
     *                                            appartiene a una richiesta già registrata: va ripetuto più tardi
     */
    RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio);

    /**
     * Legge una pagina delle richieste inviate dalla OPT autenticata.
     *
     * @param attore identità verificata della OPT titolare
     * @param ricerca nome della misura, stato, ordine e pagina
     * @return pagina delle richieste proprie, eventualmente vuota
     * @throws SecurityException se l'attore non è una OPT autorizzata
     */
    Pagina<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore, RicercaRichieste ricerca);

    /**
     * Legge una pagina delle richieste aperte, in ordine cronologico di invio salvo diversa richiesta.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param ricerca nome di misura, OPT o comune, stato, ordine e pagina
     * @return pagina della coda con richieste Creata, Presa in carico e In programmazione
     * @throws SecurityException se l'attore non è il Banco
     */
    Pagina<RichiestaSintesi> codaBanco(IdentitaAutenticata attore, RicercaRichieste ricerca);

    /**
     * Legge una pagina della coda del Banco con i riferimenti necessari alla sua presentazione, letti nella stessa
     * consultazione invece che con un dettaglio per riga, e i conteggi per stato di tutta la coda.
     * @param attore identità verificata del Banco
     * @param ricerca come per {@link #codaBanco(IdentitaAutenticata, RicercaRichieste)}
     * @return voci della pagina nello stesso ordine di {@link #codaBanco(IdentitaAutenticata, RicercaRichieste)}
     * @throws SecurityException se l'attore non è il Banco
     */
    CodaBanco codaBancoConRiferimenti(IdentitaAutenticata attore, RicercaRichieste ricerca);

    /**
     * Conta le richieste arrivate dopo l'ultima apertura della Coda di questo account e non ancora prese in carico,
     * per il contatore della voce «Richieste» del Banco. Le richieste da prendere in carico restano lavoro comune
     * di tutti gli account e si vedono nella Coda; il contatore dice solo che cosa è arrivato di nuovo.
     *
     * @param attore identità verificata del Banco
     * @return richieste nello stato {@link StatoRichiesta#CREATA} inviate dopo l'ultima apertura, tutte se l'account
     *         non ha mai aperto la Coda
     * @throws SecurityException se l'attore non è il Banco
     */
    long contaRichiesteNuove(IdentitaAutenticata attore);

    /**
     * Registra che l'account del Banco ha aperto la Coda: il contatore delle richieste nuove riparte da zero.
     *
     * @param attore identità verificata del Banco
     * @throws SecurityException se l'attore non è il Banco
     */
    void segnaCodaAperta(IdentitaAutenticata attore);

    /**
     * Ricerca in un elenco di richieste, valida su tutto l'elenco e non solo sulla pagina.
     *
     * @param testo parole da cercare nel nome della misura e, nella coda, anche dell'OPT e del comune: ciascuna deve
     *              comparire in uno di questi nomi; vuoto per non filtrare
     * @param stato stato delle richieste cercate; {@code null} per tutti
     * @param piuRecentiPrima dalla richiesta inviata più di recente invece che in ordine di arrivo
     * @param pagina pagina da leggere
     */
    record RicercaRichieste(String testo, StatoRichiesta stato, boolean piuRecentiPrima, Paginazione pagina) {

        /** Prima pagina in ordine di arrivo, senza filtri. */
        public static final RicercaRichieste PRIMA_PAGINA = new RicercaRichieste("", null, false, Paginazione.PRIMA);

        /** Toglie gli spazi iniziali e finali dal testo, che senza valore vale «nessun filtro». */
        public RicercaRichieste {
            testo = testo == null ? "" : testo.strip();
            Objects.requireNonNull(pagina, "pagina");
        }
    }

    /**
     * Una pagina della coda del Banco.
     *
     * @param voci voci della pagina
     * @param perStato richieste aperte per stato in tutta la coda, senza filtri
     */
    record CodaBanco(Pagina<VoceCodaBanco> voci, Map<StatoRichiesta, Long> perStato) {

        /** Crea una copia immutabile dei conteggi per stato. */
        public CodaBanco {
            perStato = Map.copyOf(perStato);
        }
    }

    /**
     * Voce della coda del Banco con OPT titolare e comune della richiesta.
     * @param richiesta sintesi della richiesta
     * @param titolareId account della OPT richiedente
     * @param comuneCodice codice del comune indicato nella richiesta
     * @param azioni comandi che il Banco può eseguire ora sulla richiesta, non modificabile
     */
    record VoceCodaBanco(RichiestaSintesi richiesta, UUID titolareId, String comuneCodice,
            Set<AzioneRichiesta> azioni) {}

    /**
     * Consulta la pratica con i soli dati visibili al Banco, alla OPT titolare o all'erogatore
     * assegnato. Una consultazione conserva lo stato corrente.
     *
     * <p>Il numero di persone del nucleo, quando registrato, è visibile al Banco e alla OPT titolare.</p>
     *
     * @param attore identità verificata del richiedente
     * @param richiestaId identificativo della pratica
     * @return dettaglio filtrato per il richiedente
     * @throws SecurityException se l'attore non ha accesso alla pratica
     * @throws NoSuchElementException se la pratica non esiste
     */
    RichiestaDettaglio consultaRichiesta(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Consulta più pratiche in una sola lettura, con le stesse regole di
     * {@link #consultaRichiesta(IdentitaAutenticata, UUID)} applicate a ciascuna.
     * Le pratiche inesistenti o non consultabili dall'attore sono omesse.
     * @param attore identità verificata
     * @param richiestaIds identificativi delle pratiche
     * @return dettagli consultabili, nell'ordine degli identificativi richiesti
     */
    List<RichiestaDettaglio> consultaRichieste(IdentitaAutenticata attore, Collection<UUID> richiestaIds);
}
