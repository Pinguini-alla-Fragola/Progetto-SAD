package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Snapshot JSON a singolo scrittore, aggiornato atomicamente sul volume del monitor. */
final class FileStorico {
    private static final Logger LOG = LoggerFactory.getLogger(FileStorico.class);
    private final Path file;
    private final JsonMapper json;
    private volatile boolean originaleDaConservare;

    FileStorico(Path file, JsonMapper json) {
        this.file = file.toAbsolutePath();
        this.json = json;
    }

    /** Vero se l'ultima lettura ha trovato il file illeggibile e un salvataggio non lo ha ancora sostituito. */
    boolean illeggibile() {
        return originaleDaConservare;
    }

    <T> T carica(TypeReference<T> tipo, Predicate<T> valido, Supplier<T> vuoto) {
        try {
            T dati = json.readerFor(tipo).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(Files.readAllBytes(file));
            if (dati == null || !valido.test(dati)) throw new IOException("Contenuto dello storico non valido");
            originaleDaConservare = false;
            return dati;
        } catch (NoSuchFileException e) {
            originaleDaConservare = false;
            return vuoto.get();
        } catch (IOException | JacksonException e) {
            originaleDaConservare = true;
            LOG.warn("Storico illeggibile in {}. Il monitor riparte con nuovi campioni in memoria.", file, e);
            return vuoto.get();
        }
    }

    boolean salva(Object dati) {
        try {
            Files.createDirectories(file.getParent());
            Path temporaneo = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temporaneo, json.writeValueAsBytes(dati));
            if (originaleDaConservare && !Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Storico non regolare");
                Path copia = file.resolveSibling(file.getFileName() + ".illeggibile-" + UUID.randomUUID());
                Files.move(file, copia);
                LOG.warn("Storico originale conservato in {}", copia);
            }
            originaleDaConservare = false;
            Files.move(temporaneo, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | JacksonException e) {
            LOG.warn("Salvataggio dello storico {} rinviato", file, e);
            return false;
        }
    }
}
