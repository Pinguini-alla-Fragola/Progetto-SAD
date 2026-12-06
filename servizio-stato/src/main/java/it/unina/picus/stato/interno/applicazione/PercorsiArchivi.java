package it.unina.picus.stato.interno.applicazione;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

/**
 * I file in cui il servizio scrive. Devono essere tutti diversi, compresi i file temporanei, altrimenti due archivi
 * si sovrascriverebbero: in quel caso il servizio non parte e segnala la configurazione errata.
 *
 * @param storico      storico giornaliero della disponibilità
 * @param incidenti    incidenti pubblicati dal team
 * @param manutenzioni manutenzioni pubblicate dal team
 */
record PercorsiArchivi(Path storico, Path incidenti, Path manutenzioni) {
    private static final String NOME_INCIDENTI = "incidenti.json";
    private static final String NOME_MANUTENZIONI = "manutenzioni.json";

    PercorsiArchivi {
        var tutti = List.of(storico, incidenti, manutenzioni);
        var visti = new HashSet<Path>();
        for (Path archivio : tutti) {
            visti.add(archivio);
            visti.add(ArchivioElencoSuFile.temporaneo(archivio));
        }
        if (visti.size() != tutti.size() * 2) {
            throw new IllegalArgumentException("stato.archivio, stato.gestione.archivio-incidenti e "
                    + "stato.gestione.archivio-manutenzioni devono indicare file diversi");
        }
    }

    /** Gli archivi senza percorso esplicito stanno accanto allo storico giornaliero. */
    static PercorsiArchivi da(ProprietaStato stato, ProprietaGestione gestione) {
        return new PercorsiArchivi(stato.archivio(),
                gestione.archivioIncidenti() != null ? gestione.archivioIncidenti()
                        : stato.archivio().resolveSibling(NOME_INCIDENTI),
                gestione.archivioManutenzioni() != null ? gestione.archivioManutenzioni()
                        : stato.archivio().resolveSibling(NOME_MANUTENZIONI));
    }
}
