package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.List;
import java.util.Set;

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
        verificaPercorsiDistinti(stato.archivio(), file);
        this.json = json;
    }

    /** Storico giornaliero e incidenti non devono scriversi a vicenda, nemmeno attraverso i file temporanei. */
    private static void verificaPercorsiDistinti(Path storico, Path incidenti) {
        var delloStorico = Set.of(storico, temporaneo(storico));
        var degliIncidenti = Set.of(incidenti, temporaneo(incidenti));
        if (!Collections.disjoint(delloStorico, degliIncidenti)) {
            throw new IllegalArgumentException(
                    "stato.archivio e stato.gestione.archivio-incidenti devono indicare file diversi");
        }
    }

    private static Path temporaneo(Path archivio) {
        return archivio.resolveSibling(archivio.getFileName() + ".tmp");
    }

    @Override
    public List<Incidente> carica() {
        if (Files.notExists(file)) return List.of();
        try {
            List<Incidente> dati = json.readerFor(TIPO).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(Files.readAllBytes(file));
            if (dati == null || dati.contains(null)) {
                throw new IOException("Il file non contiene un elenco di incidenti completo");
            }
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
            Path temporaneo = temporaneo(file);
            Files.write(temporaneo, json.writeValueAsBytes(incidenti));
            Files.move(temporaneo, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Salvataggio degli incidenti non riuscito: " + file, e);
        }
    }
}
