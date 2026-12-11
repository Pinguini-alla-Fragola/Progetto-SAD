package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Sostituzione atomica di un archivio: i dati vanno in un file temporaneo, forzato su disco, che poi prende il posto
 * del definitivo con un solo spostamento. Un'interruzione lascia il file precedente o quello nuovo, mai metà file,
 * anche dopo una mancanza di corrente.
 */
final class ScritturaAtomica {

    private ScritturaAtomica() {
    }

    /** File in cui si scrive prima di sostituire quello definitivo. */
    static Path temporaneo(Path archivio) {
        return archivio.resolveSibling(archivio.getFileName() + ".tmp");
    }

    /** Scrive e sostituisce in un passo solo. */
    static void scrivi(Path file, byte[] dati) throws IOException {
        sostituisci(prepara(file, dati), file);
    }

    /** Scrive il temporaneo e lo forza su disco, senza toccare il file definitivo. */
    static Path prepara(Path file, byte[] dati) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporaneo = temporaneo(file);
        try (var canale = FileChannel.open(temporaneo, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            var buffer = ByteBuffer.wrap(dati);
            while (buffer.hasRemaining()) canale.write(buffer);
            canale.force(true);
        }
        return temporaneo;
    }

    /** Il temporaneo prende il posto del definitivo. */
    static void sostituisci(Path temporaneo, Path file) throws IOException {
        Files.move(temporaneo, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
