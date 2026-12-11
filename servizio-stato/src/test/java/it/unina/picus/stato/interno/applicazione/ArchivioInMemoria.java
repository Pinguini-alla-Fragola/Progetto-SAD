package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Archivio delle prove, in memoria: le prove riguardano le regole dei registri, non il file. Conta i salvataggi e può
 * fingere un file illeggibile o un salvataggio non riuscito.
 */
final class ArchivioInMemoria<T> implements ArchivioElenco<T> {
    private List<T> contenuto = new ArrayList<>();
    private int salvataggi;
    private boolean illeggibile;
    private boolean salvataggioFallisce;

    @Override
    public List<T> carica() {
        if (illeggibile) throw new IllegalStateException("Archivio di prova illeggibile");
        return List.copyOf(contenuto);
    }

    @Override
    public void salva(List<T> elementi) {
        if (salvataggioFallisce) throw new UncheckedIOException(new IOException("Disco di prova pieno"));
        contenuto = new ArrayList<>(elementi);
        salvataggi++;
    }

    List<T> contenuto() {
        return List.copyOf(contenuto);
    }

    int salvataggi() {
        return salvataggi;
    }

    void illeggibile(boolean valore) {
        illeggibile = valore;
    }

    void salvataggioFallisce(boolean valore) {
        salvataggioFallisce = valore;
    }
}
