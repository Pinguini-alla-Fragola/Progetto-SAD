package it.unina.picus.stato;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Storico giornaliero del monitor ({@code stato.archivio}) in una cartella temporanea propria di ogni contesto di
 * prova. I test non leggono né modificano lo storico personale ({@code ~/.picus/stato/giorni.json}) e i contesti non
 * condividono il file tra loro o con esecuzioni precedenti. Dove il servizio non ha ancora lo storico la proprietà
 * resta inutilizzata. La cartella si cancella all'uscita della JVM, dopo la chiusura dei contesti che la usano.
 */
final class StoricoDiProva {
    private final Path cartella;

    private StoricoDiProva(Path cartella) {
        this.cartella = cartella;
    }

    static StoricoDiProva nuovo() {
        try {
            StoricoDiProva storico = new StoricoDiProva(Files.createTempDirectory("picus-stato-test-"));
            Runtime.getRuntime().addShutdownHook(new Thread(storico::elimina, "elimina-storico-di-prova"));
            return storico;
        } catch (IOException e) {
            throw new UncheckedIOException("Cartella temporanea per lo storico non creata", e);
        }
    }

    /** File dello storico, che il monitor crea al primo salvataggio. */
    Path file() {
        return cartella.resolve("giorni.json");
    }

    void registra(DynamicPropertyRegistry registro) {
        registro.add("stato.archivio", () -> file().toString());
    }

    private void elimina() {
        if (!Files.exists(cartella)) {
            return;
        }
        try (Stream<Path> percorsi = Files.walk(cartella)) {
            percorsi.sorted(Comparator.reverseOrder()).forEach(StoricoDiProva::eliminaSePossibile);
        } catch (IOException | UncheckedIOException e) {
            // Resta una cartella temporanea: non tocca lo storico personale né altri contesti.
        }
    }

    private static void eliminaSePossibile(Path percorso) {
        try {
            Files.deleteIfExists(percorso);
        } catch (IOException e) {
            // Un file ancora aperto resta nella cartella temporanea del sistema.
        }
    }
}
