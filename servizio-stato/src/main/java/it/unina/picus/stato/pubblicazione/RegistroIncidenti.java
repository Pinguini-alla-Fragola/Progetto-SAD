package it.unina.picus.stato.pubblicazione;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.pubblicazione.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.pubblicazione.StatoPubblico.Incidente;
import it.unina.picus.stato.pubblicazione.StatoPubblico.StatoServizio;
import it.unina.picus.stato.registro.ComponenteMonitorato;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Un episodio per componente dal primo campione anomalo al primo campione operativo. */
@Component
class RegistroIncidenti {
    private final FileStorico file;
    private final List<Incidente> eventi;
    private boolean modificato;

    RegistroIncidenti(@Value("${stato.archivio:${user.home}/.picus/stato/giorni.json}") Path giornaliero,
                      JsonMapper json) {
        file = new FileStorico(giornaliero.resolveSibling(giornaliero.getFileName() + ".incidenti.json"), json);
        eventi = file.carica(new TypeReference<>() {}, letti -> letti.stream().allMatch(RegistroIncidenti::valido),
                ArrayList::new);
    }

    private static boolean valido(Incidente e) {
        return e != null && e.id() != null && e.titolo() != null && e.impatto() != null && e.iniziatoIl() != null
                && (e.risoltoIl() == null || !e.risoltoIl().isBefore(e.iniziatoIl()))
                && e.componenti() != null && e.componenti().size() == 1 && e.componenti().getFirst() != null
                && e.aggiornamenti() != null && !e.aggiornamenti().isEmpty()
                && e.aggiornamenti().stream().allMatch(a -> a != null && a.pubblicatoIl() != null && a.testo() != null);
    }

    void rileva(ComponenteMonitorato servizio, StatoServizio stato, Instant quando) {
        var aperto = eventi.stream().filter(e -> e.risoltoIl() == null && e.componenti().contains(servizio.id()))
                .findFirst();
        if (stato == StatoServizio.OPERATIVO) {
            aperto.ifPresent(e -> aggiorna(e, e.impatto(), quando, true, "La sonda ha rilevato il ripristino."));
            return;
        }
        if (stato != StatoServizio.DEGRADATO && stato != StatoServizio.NON_DISPONIBILE) return;
        String impatto = stato == StatoServizio.DEGRADATO ? "MINORE" : servizio.essenziale() ? "CRITICO" : "RILEVANTE";
        String testo = stato == StatoServizio.DEGRADATO ? "La sonda ha rilevato un rallentamento."
                : "La sonda ha rilevato l’indisponibilità.";
        if (aperto.isEmpty()) {
            eventi.add(new Incidente(UUID.randomUUID().toString(), "Disservizio di " + servizio.nome(), impatto,
                    List.of(servizio.id()), quando, null, List.of(new Aggiornamento(quando, testo))));
            modificato = true;
        } else if (aperto.get().impatto().equals("MINORE") && stato == StatoServizio.NON_DISPONIBILE) {
            aggiorna(aperto.get(), impatto, quando, false, testo);
        }
    }

    private void aggiorna(Incidente evento, String impatto, Instant quando, boolean risolto, String testo) {
        // Un aggiustamento dell'orologio non può invertire l'ordine degli estremi pubblicati.
        Instant precedente = evento.aggiornamenti().getLast().pubblicatoIl();
        Instant fine = quando.isBefore(precedente) ? precedente : quando;
        var aggiornamenti = new ArrayList<>(evento.aggiornamenti());
        aggiornamenti.add(new Aggiornamento(fine, testo));
        eventi.set(eventi.indexOf(evento), new Incidente(evento.id(), evento.titolo(), impatto, evento.componenti(),
                evento.iniziatoIl(), risolto ? fine : null, List.copyOf(aggiornamenti)));
        modificato = true;
    }

    /** Un nuovo avvio conserva gli incidenti aperti. Il primo campione successivo può chiuderli. */
    List<Incidente> pubblica(Instant dal, List<String> attivi) {
        modificato |= eventi.removeIf(e -> !attivi.contains(e.componenti().getFirst())
                || (e.risoltoIl() != null && e.risoltoIl().isBefore(dal)));
        if (modificato && file.salva(eventi)) modificato = false;
        return List.copyOf(eventi);
    }
}
