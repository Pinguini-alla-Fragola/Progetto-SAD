package it.unina.picus.utenze.interno.applicazione;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Le misure indicate da una riga del CSV degli operatori, lette dalla cella e confrontate con il catalogo. Un nuovo
 * operatore riceve solo misure attive; per uno già registrato valgono anche le sue associazioni storiche, che
 * l'esportazione riporta anche se nel frattempo la misura è stata disattivata.
 *
 * @param cella codici letti dalla cella
 * @param attive identificativo delle misure attive per codice
 */
record MisureRichieste(CellaMisure.Lettura cella, Map<String, Long> attive) {

    MisureRichieste {
        Objects.requireNonNull(cella);
        attive = Map.copyOf(attive);
    }

    /** Identificativi delle misure attive indicate, per il modulo «Nuovo operatore». */
    List<Long> idAttive() {
        return cella.codici().stream().map(attive::get).filter(Objects::nonNull).toList();
    }

    /**
     * Motivi per cui la riga non può creare un nuovo operatore.
     *
     * @return cella ambigua o misure non attive, eventualmente nessuno
     */
    List<String> erroriPerNuovo() {
        List<String> errori = new ArrayList<>(ambiguita(attive.keySet()));
        List<String> sconosciute = cella.codici().stream().filter(codice -> !attive.containsKey(codice)).toList();
        if (!sconosciute.isEmpty()) {
            errori.add("Misure non trovate o non attive: " + String.join(", ", sconosciute) + ".");
        }
        return errori;
    }

    /**
     * Motivi per cui la riga non si può confrontare con l'operatore registrato.
     *
     * @param registrate codici delle misure già associate all'operatore, anche disattivate
     * @return cella ambigua, eventualmente nessuno
     */
    List<String> erroriPerRegistrato(Collection<String> registrate) {
        Set<String> note = new HashSet<>(attive.keySet());
        note.addAll(registrate);
        return ambiguita(note);
    }

    /**
     * Dice se la riga indica proprio le misure registrate.
     *
     * @param registrate codici delle misure già associate all'operatore, anche disattivate
     * @return {@code true} se gli insiemi di codici coincidono
     */
    boolean uguali(Collection<String> registrate) {
        return cella.insieme().equals(Set.copyOf(registrate));
    }

    private List<String> ambiguita(Collection<String> note) {
        List<String> ambigui = cella.ambigui(note);
        if (ambigui.isEmpty()) {
            return List.of();
        }
        String codice = ambigui.getFirst();
        return List.of("Cella misure ambigua: «" + codice + "» è il codice di una sola misura ma si legge anche come più misure. "
                + "Scrivi la virgola interna al codice come \\, (per esempio " + CellaMisure.scrivi(List.of(codice))
                + ") e separa le misure con la virgola.");
    }
}
