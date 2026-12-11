package it.unina.picus.stato.interno.applicazione;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

/**
 * I file in cui il servizio scrive. Devono essere tutti diversi, compresi i file temporanei e quello dei disservizi
 * automatici accanto allo storico, altrimenti due archivi si sovrascriverebbero (#495): in quel caso il servizio non
 * parte e segnala la configurazione errata. Il confronto avviene sui percorsi assoluti, così {@code ./a.json} e
 * {@code a.json} sono lo stesso file.
 *
 * @param storico      storico giornaliero della disponibilità
 * @param incidenti    incidenti pubblicati dal team
 * @param manutenzioni manutenzioni pubblicate dal team
 */
record PercorsiArchivi(Path storico, Path incidenti, Path manutenzioni) {
    private static final String NOME_INCIDENTI = "incidenti.json";
    private static final String NOME_MANUTENZIONI = "manutenzioni.json";

    PercorsiArchivi {
        var tutti = scrivibili(storico, incidenti, manutenzioni);
        var visti = new HashSet<Path>();
        for (Path archivio : tutti) {
            Path assoluto = archivio.toAbsolutePath().normalize();
            visti.add(assoluto);
            visti.add(ScritturaAtomica.temporaneo(assoluto));
        }
        if (visti.size() != tutti.size() * 2) {
            throw new IllegalArgumentException("stato.archivio, stato.gestione.archivio-incidenti e "
                    + "stato.gestione.archivio-manutenzioni devono indicare file diversi, anche da "
                    + RegistroDisservizi.archivio(storico).getFileName() + ", dove il servizio registra i disservizi "
                    + "rilevati dalle sonde");
        }
    }

    /** Tutti i file in cui il servizio scrive, compreso quello dei disservizi automatici accanto allo storico. */
    List<Path> scrivibili() {
        return scrivibili(storico, incidenti, manutenzioni);
    }

    private static List<Path> scrivibili(Path storico, Path incidenti, Path manutenzioni) {
        return List.of(storico, incidenti, manutenzioni, RegistroDisservizi.archivio(storico));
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
