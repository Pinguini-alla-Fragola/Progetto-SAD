package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import org.springframework.stereotype.Component;

import it.unina.picus.stato.interno.dominio.Incidente;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Archivio JSON a singolo scrittore. Scrive un file temporaneo e lo sposta, così un errore non lascia metà file. */
@Component
class ArchivioIncidentiSuFile implements ArchivioIncidenti {
    private static final String NOME_PREDEFINITO = "incidenti.json";
    private static final TypeReference<List<Incidente>> TIPO = new TypeReference<>() {};

    private final Path file;
    private final JsonMapper json;

    ArchivioIncidentiSuFile(ProprietaStato stato, ProprietaGestione gestione, JsonMapper json) {
        this.file = gestione.archivioIncidenti() != null
                ? gestione.archivioIncidenti() : stato.archivio().resolveSibling(NOME_PREDEFINITO);
        this.json = json;
    }

    @Override
    public List<Incidente> carica() {
        if (Files.notExists(file)) return List.of();
        try {
            List<Incidente> dati = json.readerFor(TIPO).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(Files.readAllBytes(file));
            if (dati == null) throw new IOException("Il file non contiene un elenco di incidenti");
            return dati;
        } catch (IOException | JacksonException e) {
            // Ripartire da un archivio vuoto cancellerebbe gli incidenti al primo salvataggio.
            throw new IllegalStateException("Archivio degli incidenti illeggibile: " + file, e);
        }
    }

    @Override
    public void salva(List<Incidente> incidenti) {
        try {
            Files.createDirectories(file.getParent());
            Path temporaneo = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temporaneo, json.writeValueAsBytes(incidenti));
            Files.move(temporaneo, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Salvataggio degli incidenti non riuscito: " + file, e);
        }
    }
}
