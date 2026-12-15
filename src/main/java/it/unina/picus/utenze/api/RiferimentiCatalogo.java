package it.unina.picus.utenze.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Porta con cui il modulo Utenze verifica e mostra i riferimenti al Catalogo, fornita dal modulo Catalogo.
 * Così Utenze non dipende dal Catalogo: è il Catalogo a implementarla, come per {@code DestinatariAvvisi}.
 */
public interface RiferimentiCatalogo {

    /**
     * Verifica che il comune scelto sia presente nel catalogo.
     *
     * @param codice codice del comune scelto
     * @return vero se il comune esiste nel catalogo
     */
    boolean comuneEsiste(String codice);

    /**
     * Risolve un riferimento al comune nel codice usato dalla persistenza.
     *
     * @param codice codice interno o codice ISTAT del comune
     * @return codice canonico del comune, se esiste
     */
    Optional<String> codiceComuneCanonico(String codice);

    /**
     * Verifica che la misura scelta esista e sia attiva. Una misura disattivata resta solo per lo storico.
     *
     * @param misuraId identificativo della misura scelta
     * @return vero se la misura esiste ed è attiva
     */
    boolean misuraAttiva(long misuraId);

    /**
     * Nome e provincia di un comune, con cui si cerca l'indirizzo della sede di un'OPT.
     *
     * @param codice codice del comune nel catalogo
     * @return luogo del comune, se esiste
     */
    Optional<LuogoComune> luogoComune(String codice);

    /**
     * Comuni che il Banco può scegliere nei moduli delle proprie pagine, nell'ordine del catalogo.
     *
     * @return comuni selezionabili, eventualmente nessuno
     */
    List<ComuneSelezionabile> comuniSelezionabili();

    /**
     * Nomi dei comuni richiesti, indicizzati per codice canonico. I codici sconosciuti non compaiono.
     *
     * @param codici codici interni o ISTAT dei comuni
     * @return nome di ciascun comune trovato
     */
    Map<String, String> nomiComuni(Collection<String> codici);

    /**
     * Risolve in blocco i comuni dell'anagrafica da esportare, conservando gli zeri iniziali.
     *
     * @param codici codici canonici dei comuni
     * @return codici ISTAT a sei cifre per codice canonico, omettendo quelli non disponibili
     */
    Map<String, String> codiciIstatComuni(Collection<String> codici);

    /**
     * Codici di catalogo delle misure indicate, anche disattivate, per l'anagrafica degli operatori da esportare.
     *
     * @param misuraIds identificativi delle misure
     * @return codice di ciascuna misura trovata, per identificativo
     */
    Map<Long, String> codiciMisure(Collection<Long> misuraIds);

    /**
     * Misure attive per codice di catalogo, con cui si leggono le misure indicate nel CSV degli operatori.
     *
     * @return identificativo di ciascuna misura attiva, per codice
     */
    Map<String, Long> misureAttivePerCodice();

    /**
     * Comuni il cui nome contiene la parola indicata, senza distinguere maiuscole e accenti, per cercare gli account
     * per comune.
     *
     * @param parola una parola del testo cercato, non vuota
     * @return codici canonici dei comuni trovati, eventualmente nessuno
     */
    Set<String> cercaComuniPerNome(String parola);

    /**
     * Nome del comune affiancato dalla provincia o città metropolitana, per distinguere le omonimie.
     *
     * @param codice codice interno o ISTAT del comune
     * @return etichetta completa, se il comune esiste
     */
    Optional<String> etichettaComune(String codice);

    /**
     * Comune in cui cercare un indirizzo.
     *
     * @param nome denominazione ufficiale
     * @param provincia provincia o città metropolitana, se nota
     */
    record LuogoComune(String nome, String provincia) {}

    /**
     * Comune proposto in un elenco di scelta.
     *
     * @param codice codice canonico del comune
     * @param nome denominazione ufficiale
     * @param descrizioneTerritoriale provincia o città metropolitana, vuota se non nota
     * @param etichettaCompleta nome seguito dal riferimento territoriale
     */
    record ComuneSelezionabile(String codice, String nome, String descrizioneTerritoriale, String etichettaCompleta) {}
}
