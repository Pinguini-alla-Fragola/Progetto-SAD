package it.unina.picus.stato.interno.applicazione;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.Incidente;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Un episodio per componente dalla conferma del disservizio al primo campione operativo. */
@Component
class RegistroDisservizi {
    private static final Set<String> IMPATTI =
            Arrays.stream(Impatto.values()).map(Enum::name).collect(Collectors.toUnmodifiableSet());

    private final FileStorico file;
    private final List<Incidente> eventi;
    private boolean modificato;
    /** Ultimo elenco pubblicabile: già pieno all'avvio, così un episodio aperto resta visibile prima del primo ciclo. */
    private volatile List<Incidente> pubblicati;

    RegistroDisservizi(ProprietaStato proprieta, JsonMapper json) {
        var giornaliero = proprieta.archivio();
        file = new FileStorico(giornaliero.resolveSibling(giornaliero.getFileName() + ".incidenti.json"), json);
        eventi = file.carica(new TypeReference<>() {}, letti -> letti.stream().allMatch(RegistroDisservizi::valido),
                ArrayList::new);
        pubblicati = List.copyOf(eventi);
    }

    /** Disservizi rilevati e se lo storico era leggibile: con l'archivio illeggibile l'elenco è sconosciuto. */
    record Elenco(List<Incidente> incidenti, boolean disponibile) {}

    Elenco elenco() {
        return new Elenco(pubblicati, !file.illeggibile());
    }

    private static boolean valido(Incidente e) {
        return e != null && e.id() != null && e.titolo() != null && e.impatto() != null && IMPATTI.contains(e.impatto()) && e.iniziatoIl() != null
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
    void pubblica(Instant dal, List<String> attivi) {
        modificato |= eventi.removeIf(e -> !attivi.contains(e.componenti().getFirst())
                || (e.risoltoIl() != null && e.risoltoIl().isBefore(dal)));
        if (modificato && file.salva(eventi)) modificato = false;
        pubblicati = List.copyOf(eventi);
    }
}
