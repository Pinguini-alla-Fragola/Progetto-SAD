package it.unina.picus.richieste.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Archivio degli esiti consultato dal Banco (#394): le richieste Confermate, Rifiutate o Annullate con la data del
 * loro esito attuale. Le richieste in lavorazione restano nella coda e non compaiono qui.
 */
public interface ArchivioEsitiApi {

    /**
     * Legge una pagina dell'archivio. Mancano le richieste delle OPT i cui dati hanno superato il periodo di
     * conservazione dopo la revoca dell'account (#42).
     *
     * @param attore identità verificata del Banco
     * @param ricerca testo, esito, periodo, ordine e pagina
     * @return pagina degli esiti, eventualmente vuota
     * @throws SecurityException se l'attore non è il Banco
     * @throws DatiRichiestaNonValidiException se l'esito cercato non è Confermata, Rifiutata o Annullata
     */
    Pagina<VoceArchivio> archivio(IdentitaAutenticata attore, RicercaArchivio ricerca);

    /**
     * Ricerca nell'archivio, valida su tutto l'archivio e non solo sulla pagina. Il periodo è fatto di giorni interi
     * a Roma, primo e ultimo compresi; un periodo che finisce prima di iniziare non trova nulla.
     *
     * @param testo parole da cercare nel nome della misura, della OPT o del comune; vuoto per non filtrare
     * @param esito esito cercato; {@code null} per tutti
     * @param dal primo giorno dell'esito, {@code null} senza limite
     * @param al ultimo giorno dell'esito, {@code null} senza limite
     * @param piuRecentiPrima dall'esito più recente invece che dal meno recente
     * @param pagina pagina da leggere
     */
    record RicercaArchivio(String testo, StatoRichiesta esito, LocalDate dal, LocalDate al,
            boolean piuRecentiPrima, Paginazione pagina) {

        /** Toglie gli spazi iniziali e finali dal testo, che senza valore vale «nessun filtro». */
        public RicercaArchivio {
            testo = testo == null ? "" : testo.strip();
            Objects.requireNonNull(pagina, "pagina");
        }
    }

    /**
     * Voce dell'archivio. Non contiene la descrizione né altri dati sulle persone assistite.
     *
     * @param richiesta sintesi con misura ed esito attuale
     * @param titolareId account della OPT richiedente
     * @param comuneCodice codice del comune indicato nella richiesta
     * @param esitoIl istante dell'esito attuale; {@code null} per gli esiti precedenti allo storico delle
     *                transizioni, di cui la data non è nota
     * @param statoPrimaAnnullamento stato da cui la richiesta è stata annullata, se noto; per esempio
     *                               {@link StatoRichiesta#CONFERMATA} per un annullamento dopo la conferma
     */
    record VoceArchivio(RichiestaSintesi richiesta, UUID titolareId, String comuneCodice, Instant esitoIl,
            StatoRichiesta statoPrimaAnnullamento) {}
}
