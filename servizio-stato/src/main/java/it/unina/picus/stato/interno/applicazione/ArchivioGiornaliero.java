package it.unina.picus.stato.interno.applicazione;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ConfermaDisservizi;
import it.unina.picus.stato.interno.dominio.FinestraConservazione;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Archivio locale a singolo scrittore. Conserva il peggior stato confermato del giorno anche dopo un riavvio. */
@Component
@DependsOn("bloccoArchivi")
class ArchivioGiornaliero {
    private final FileStorico file;
    private final Map<String, Map<LocalDate, StatoServizio>> servizi;
    private boolean modificato;

    ArchivioGiornaliero(ProprietaStato proprieta, JsonMapper json) {
        file = new FileStorico(proprieta.archivio(), json);
        servizi = file.carica(new TypeReference<>() {}, registro -> registro.values().stream().allMatch(
                giorni -> giorni != null && !giorni.containsKey(null) && !giorni.containsValue(null)), HashMap::new);
    }

    /**
     * Rimuove le date fuori dalla {@link FinestraConservazione}. Anche i servizi tolti dalla configurazione restano
     * finché hanno giorni nella finestra: se tornano, il loro storico è intatto.
     */
    void limita(LocalDate oggi) {
        LocalDate primo = FinestraConservazione.primoGiorno(oggi);
        for (var giorni : servizi.values()) {
            modificato |= giorni.keySet().removeIf(data -> data.isBefore(primo) || data.isAfter(oggi));
        }
        modificato |= servizi.values().removeIf(Map::isEmpty);
    }

    /** Restituisce una copia immutabile che il controller può leggere mentre arriva il campione successivo. */
    Map<LocalDate, StatoServizio> registra(String id, LocalDate data, StatoServizio stato) {
        var giorni = servizi.computeIfAbsent(id, k -> new HashMap<>());
        var precedente = giorni.get(data);
        if (precedente == null || ConfermaDisservizi.piuGrave(stato, precedente)) {
            giorni.put(data, stato);
            modificato = true;
        }
        return Map.copyOf(giorni);
    }

    /** Sostituisce il file completo sullo stesso volume. In caso di errore mantiene i dati e ritenta al prossimo giro. */
    void salva() {
        if (modificato && file.salva(servizi)) modificato = false;
    }
}
