package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Archivio JSON a singolo scrittore. Scrive un file temporaneo e lo sposta, così un errore non lascia metà file. */
final class ArchivioElencoSuFile<T> implements ArchivioElenco<T> {
    private final String nome;
    private final Path file;
    private final TypeReference<List<T>> tipo;
    private final JsonMapper json;

    ArchivioElencoSuFile(String nome, Path file, TypeReference<List<T>> tipo, JsonMapper json) {
        this.nome = nome;
        this.file = file;
        this.tipo = tipo;
        this.json = json;
    }

    /** File in cui si scrive prima di sostituire quello definitivo. */
    static Path temporaneo(Path archivio) {
        return archivio.resolveSibling(archivio.getFileName() + ".tmp");
    }

    @Override
    public List<T> carica() {
        if (Files.notExists(file)) return List.of();
        try {
            List<T> dati = json.readerFor(tipo).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(Files.readAllBytes(file));
            if (dati == null || dati.contains(null)) {
                throw new IOException("Il file non contiene un elenco completo");
            }
            return dati;
        } catch (IOException | JacksonException e) {
            // Ripartire da un archivio vuoto cancellerebbe i dati al primo salvataggio.
            throw new IllegalStateException("Archivio " + nome + " illeggibile: " + file, e);
        }
    }

    @Override
    public void salva(List<T> elementi) {
        try {
            Files.createDirectories(file.getParent());
            Path temporaneo = temporaneo(file);
            Files.write(temporaneo, json.writeValueAsBytes(elementi));
            Files.move(temporaneo, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Salvataggio " + nome + " non riuscito: " + file, e);
        }
    }
}
