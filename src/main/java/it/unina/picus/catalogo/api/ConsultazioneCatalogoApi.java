package it.unina.picus.catalogo.api;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Riferimenti di catalogo necessari all'invio e alla consultazione delle richieste. */
public interface ConsultazioneCatalogoApi {
    /**
     * Elenca le misure selezionabili per una nuova richiesta o dichiarazione di offerta.
     * @return misure attive ordinate per codice
     */
    List<Misura> elencoMisureAttive();

    /**
     * Risolve il riferimento di richieste, dichiarazioni di offerta e conteggi già registrati,
     * anche quando la misura non è più attiva.
     * @param misuraId identificativo stabile della misura
     * @return misura trovata, oppure vuoto
     */
    Optional<Misura> cercaMisura(long misuraId);

    /**
     * Elenca i comuni utilizzabili nell'invio.
     * @return comuni censiti ordinati per nome
     */
    List<Comune> elencoComuni();

    /**
     * Risolve il codice di un comune.
     * @param codice codice presente in catalogo
     * @return comune trovato, oppure vuoto
     */
    Optional<Comune> cercaComune(String codice);

    /**
     * Cerca le misure, anche non più attive, il cui nome contiene la parola indicata, senza distinguere maiuscole e
     * accenti: serve agli elenchi degli altri moduli che registrano solo l'identificativo della misura.
     * @param parola una parola del testo cercato, non vuota
     * @return identificativi delle misure trovate, eventualmente nessuno
     */
    Set<Long> cercaMisurePerNome(String parola);

    /**
     * Cerca i comuni il cui nome contiene la parola indicata, senza distinguere maiuscole e accenti.
     * @param parola una parola del testo cercato, non vuota
     * @return codici dei comuni trovati, eventualmente nessuno
     */
    Set<String> cercaComuniPerNome(String parola);

    /**
     * Risolve in blocco più riferimenti di misura, anche non più attive, per comporre elenchi senza una lettura
     * per riga.
     * @param misuraIds identificativi da risolvere; i duplicati sono ignorati
     * @return misure trovate indicizzate per identificativo; gli identificativi sconosciuti sono assenti
     */
    default Map<Long, Misura> cercaMisure(Collection<Long> misuraIds) {
        Map<Long, Misura> trovate = new LinkedHashMap<>();
        for (Long id : misuraIds) {
            if (id != null && !trovate.containsKey(id)) {
                cercaMisura(id).ifPresent(misura -> trovate.put(id, misura));
            }
        }
        return trovate;
    }

    /**
     * Risolve in blocco più codici di comune con le stesse regole di {@link #cercaComune(String)}.
     * @param codici codici da risolvere; i duplicati sono ignorati
     * @return comuni trovati indicizzati per il codice richiesto; i codici sconosciuti sono assenti
     */
    default Map<String, Comune> cercaComuni(Collection<String> codici) {
        Map<String, Comune> trovati = new LinkedHashMap<>();
        for (String codice : codici) {
            if (codice != null && !trovati.containsKey(codice)) {
                cercaComune(codice).ifPresent(comune -> trovati.put(codice, comune));
            }
        }
        return trovati;
    }
}
