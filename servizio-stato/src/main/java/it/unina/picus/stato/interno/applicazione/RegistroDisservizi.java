package it.unina.picus.stato.interno.applicazione;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.Incidente;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.FinestraConservazione;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Un episodio per componente dalla conferma del disservizio al primo campione operativo. */
@Component
class RegistroDisservizi {
    private static final Set<String> IMPATTI =
            Arrays.stream(Impatto.values()).map(Enum::name).collect(Collectors.toUnmodifiableSet());

    private final FileStorico file;
    private final Clock orologio;
    private final List<String> attivi;
    private final List<Incidente> eventi;
    private boolean modificato;
    /** Ultimo elenco pubblicabile: già pieno all'avvio, così un episodio aperto resta visibile prima del primo ciclo. */
    private volatile List<Incidente> pubblicati;

    RegistroDisservizi(ProprietaStato proprieta, JsonMapper json, Clock orologio) {
        file = new FileStorico(archivio(proprieta.archivio()), json);
        this.orologio = orologio;
        this.attivi = proprieta.componenti().stream().map(ComponenteMonitorato::id).toList();
        eventi = leggi();
        pubblicati = visibili(orologio.instant());
    }

    /**
     * File dei disservizi automatici, accanto allo storico giornaliero: {@link PercorsiArchivi} controlla che non
     * coincida con gli archivi del team.
     *
     * @param giornaliero storico giornaliero della disponibilità
     * @return il file degli episodi rilevati dalle sonde
     */
    static Path archivio(Path giornaliero) {
        return giornaliero.resolveSibling(giornaliero.getFileName() + ".incidenti.json");
    }

    private List<Incidente> leggi() {
        return file.carica(new TypeReference<>() {}, letti -> letti.stream().allMatch(RegistroDisservizi::valido),
                ArrayList::new);
    }

    /** Gli episodi da pubblicare: quelli conservati dei soli componenti configurati. */
    private List<Incidente> visibili(Instant ora) {
        var dal = FinestraConservazione.inizio(ora);
        return eventi.stream().filter(e -> attivi.contains(componente(e)) && conservato(e, dal)).toList();
    }

    /**
     * Si conservano gli episodi risolti dentro la finestra e quelli aperti dei componenti configurati. La
     * configurazione decide cosa si pubblica, non cosa si conserva: un componente tolto e poi rimesso ritrova i suoi
     * episodi. Un suo episodio aperto, che nessuna sonda chiuderà, resta finché l'ultimo aggiornamento è nella finestra.
     */
    private boolean conservato(Incidente e, Instant dal) {
        if (e.risoltoIl() != null) return !e.risoltoIl().isBefore(dal);
        return attivi.contains(componente(e)) || !e.aggiornamenti().getLast().pubblicatoIl().isBefore(dal);
    }

    private static String componente(Incidente e) {
        return e.componenti().getFirst();
    }

    /**
     * Con lo storico illeggibile riprova la lettura a ogni ciclo: appena il file torna valido episodi e disponibilità
     * tornano senza riavviare il servizio. Gli episodi ancora da salvare si uniscono a quelli ripristinati: con lo
     * stesso ID vale la versione in memoria, che è la più recente. Due episodi aperti per lo stesso componente sono lo
     * stesso guasto visto due volte: si fondono in quello già pubblicato, il più vecchio.
     */
    void riprova() {
        if (!file.illeggibile()) return;
        var letti = leggi();
        if (file.illeggibile()) return;
        var perId = new LinkedHashMap<String, Incidente>();
        letti.forEach(e -> perId.put(e.id(), e));
        eventi.forEach(e -> perId.put(e.id(), e));
        eventi.clear();
        eventi.addAll(unisciAperti(perId.values()));
        pubblicati = visibili(orologio.instant());
    }

    /** Un solo episodio aperto per componente, come garantisce {@link #rileva}; i conclusi restano tutti. */
    private static List<Incidente> unisciAperti(Collection<Incidente> tutti) {
        var risultato = new ArrayList<Incidente>();
        var postoDelAperto = new HashMap<String, Integer>();
        for (var evento : tutti) {
            if (evento.risoltoIl() != null) {
                risultato.add(evento);
                continue;
            }
            var posto = postoDelAperto.get(evento.componenti().getFirst());
            if (posto == null) {
                postoDelAperto.put(evento.componenti().getFirst(), risultato.size());
                risultato.add(evento);
            } else {
                risultato.set(posto, fondi(risultato.get(posto), evento));
            }
        }
        return risultato;
    }

    /** Conserva identità, titolo e inizio del più vecchio; unisce la cronologia e tiene l'impatto più grave. */
    private static Incidente fondi(Incidente a, Incidente b) {
        var base = a.iniziatoIl().isAfter(b.iniziatoIl()) ? b : a;
        var aggiornamenti = Stream.concat(a.aggiornamenti().stream(), b.aggiornamenti().stream())
                .distinct().sorted(Comparator.comparing(Aggiornamento::pubblicatoIl)).toList();
        var impatto = Impatto.valueOf(a.impatto()).compareTo(Impatto.valueOf(b.impatto())) >= 0 ? a.impatto() : b.impatto();
        return new Incidente(base.id(), base.titolo(), impatto, base.componenti(), base.iniziatoIl(), null, aggiornamenti);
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
    void pubblica(Instant ora) {
        var dal = FinestraConservazione.inizio(ora);
        modificato |= eventi.removeIf(e -> !conservato(e, dal));
        if (modificato && file.salva(eventi)) modificato = false;
        pubblicati = visibili(ora);
    }
}
