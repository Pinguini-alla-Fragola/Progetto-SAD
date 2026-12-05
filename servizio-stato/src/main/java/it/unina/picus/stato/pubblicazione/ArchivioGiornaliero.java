package it.unina.picus.stato.pubblicazione;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.pubblicazione.StatoPubblico.StatoServizio;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Archivio locale a singolo scrittore. Conserva il peggior campione del giorno, anche dopo un riavvio del monitor. */
@Component
class ArchivioGiornaliero {
    private static final Logger LOG = LoggerFactory.getLogger(ArchivioGiornaliero.class);
    private static final List<StatoServizio> GRAVITA = List.of(StatoServizio.SCONOSCIUTO, StatoServizio.OPERATIVO,
            StatoServizio.IN_MANUTENZIONE, StatoServizio.DEGRADATO, StatoServizio.NON_DISPONIBILE);
    private final Path file;
    private final JsonMapper json;
    private final Map<String, Map<LocalDate, StatoServizio>> servizi;
    private boolean modificato;

    ArchivioGiornaliero(@Value("${stato.archivio:${user.home}/.picus/stato/giorni.json}") Path file,
                        JsonMapper json) throws IOException {
        this.file = file.toAbsolutePath();
        this.json = json;
        servizi = Files.exists(file) ? json.readValue(Files.readAllBytes(file), new TypeReference<>() {}) : new HashMap<>();
    }

    /** Rimuove servizi dismessi e date fuori dalla finestra inclusiva di 90 giorni. */
    void limita(LocalDate oggi, List<String> attivi) {
        modificato |= servizi.keySet().removeIf(id -> !attivi.contains(id));
        LocalDate primo = oggi.minusDays(89);
        for (var giorni : servizi.values()) {
            modificato |= giorni.keySet().removeIf(data -> data.isBefore(primo) || data.isAfter(oggi));
        }
    }

    /** Restituisce una copia immutabile che il controller può leggere mentre arriva il campione successivo. */
    Map<LocalDate, StatoServizio> registra(String id, LocalDate data, StatoServizio stato) {
        var giorni = servizi.computeIfAbsent(id, k -> new HashMap<>());
        if (!giorni.containsKey(data) || GRAVITA.indexOf(stato) > GRAVITA.indexOf(giorni.get(data))) {
            giorni.put(data, stato);
            modificato = true;
        }
        return Map.copyOf(giorni);
    }

    /** Sostituisce il file completo sullo stesso volume. In caso di errore mantiene i dati e ritenta al prossimo giro. */
    void salva() {
        if (!modificato) return;
        try {
            Files.createDirectories(file.getParent());
            Path temporaneo = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temporaneo, json.writeValueAsBytes(servizi));
            Files.move(temporaneo, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            modificato = false;
        } catch (IOException e) {
            LOG.warn("Salvataggio dello storico di disponibilità rinviato", e);
        }
    }
}
