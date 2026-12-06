package it.unina.picus.monitoraggio.interno.dominio;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaSintesi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

import it.unina.picus.shared.Paginazione;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Porta di persistenza e consultazione delle schede personali già inviate. */
public interface ArchivioSchedeOperatore {

    /**
     * Registra la scheda, i conteggi e il riferimento alla versione di categorie usata all'accettazione.
     *
     * @param scheda invio già validato
     * @param versioneCategorieId identificativo della configurazione di categorie applicata al periodo
     * @throws SchedaGiaInviataException se il titolare ha già inviato nello stesso periodo
     */
    void registra(SchedaOperatore scheda, UUID versioneCategorieId);

    /**
     * Cerca la scheda e verifica l'accesso prima di costruire il dettaglio.
     *
     * @param id identificativo della scheda
     * @param verificaTitolare controllo sull'account titolare letto dall'archivio
     * @return dettaglio autorizzato, oppure vuoto se la scheda è assente
     */
    Optional<SchedaOperatore> cerca(UUID id, Consumer<UUID> verificaTitolare);

    /**
     * Proietta i riferimenti alle schede dell'operatore.
     *
     * @param operatoreId account titolare
     * @return riferimenti in ordine di invio
     */
    List<SchedaSintesi> perOperatore(UUID operatoreId);

    /**
     * Proietta una pagina delle schede dell'operatore, dalla più recente.
     *
     * @param operatoreId account titolare
     * @param ricerca anno e testo cercati
     * @param pagina pagina da leggere
     * @return riferimenti della pagina
     */
    List<SchedaSintesi> perOperatore(UUID operatoreId, RicercaSchede ricerca, Paginazione pagina);

    /**
     * Conta le schede dell'operatore che rispettano la ricerca.
     *
     * @param operatoreId account titolare
     * @param ricerca anno e testo cercati
     * @return numero di schede
     */
    long contaPerOperatore(UUID operatoreId, RicercaSchede ricerca);

    /**
     * Anni in cui l'operatore ha inviato almeno una scheda, per il filtro dell'elenco.
     *
     * @param operatoreId account titolare
     * @return anni dal più recente
     */
    List<Integer> anniPerOperatore(UUID operatoreId);

    /**
     * Proietta una pagina delle schede inviate nel periodo, in ordine di invio.
     *
     * @param trimestre anno e trimestre da consultare
     * @param ricerca parole cercate e operatori corrispondenti
     * @param pagina pagina da leggere
     * @return riferimenti della pagina
     */
    List<SchedaSintesi> perTrimestre(Trimestre trimestre, RicercaSchede ricerca, Paginazione pagina);

    /**
     * Conta le schede inviate nel periodo che rispettano la ricerca.
     *
     * @param trimestre anno e trimestre da consultare
     * @param ricerca parole cercate e operatori corrispondenti
     * @return numero di schede
     */
    long contaPerTrimestre(Trimestre trimestre, RicercaSchede ricerca);

    /**
     * Serializza fino alla fine della transazione i controlli di completezza del periodo: di due invii concorrenti,
     * il secondo vede la scheda del primo e nessuno dei due crede di non essere l'ultimo.
     *
     * @param trimestre periodo da bloccare
     */
    void bloccaTrimestre(Trimestre trimestre);

    /**
     * Account che hanno inviato la scheda del periodo.
     *
     * @param trimestre periodo da consultare
     * @return titolari delle schede ricevute
     */
    Set<UUID> operatoriConScheda(Trimestre trimestre);
}
