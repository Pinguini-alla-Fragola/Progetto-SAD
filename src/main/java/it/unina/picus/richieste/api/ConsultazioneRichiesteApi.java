package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioConsultabile;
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
 * Letture delle richieste: elenco della OPT, coda del Banco e consultazione della pratica. Nessun metodo cambia lo
 * stato delle pratiche; {@link #segnaCodaAperta} registra solo l'apertura della Coda per il contatore del Banco.
 * I tipi scambiati sono in {@link RichiesteApi}.
 */
public interface ConsultazioneRichiesteApi {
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
     * Apre una singola richiesta, anche per chi deve ancora rispondere a un contatto.
     * Le operazioni che richiedono l'assegnazione usano invece {@link #consultaRichiesta}.
     *
     * @param attore identità verificata del richiedente
     * @param richiestaId identificativo della pratica
     * @return vista ordinaria o soli dati per la disponibilità se il contatto è ancora aperto
     * @throws SecurityException se l'attore non ha accesso a nessuna delle due viste
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     */
    DettaglioConsultabile consultaDettaglio(IdentitaAutenticata attore, UUID richiestaId);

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
