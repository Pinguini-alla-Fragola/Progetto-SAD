package it.unina.picus.stato.interno.applicazione;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.api.StatoPubblico.Impatto;
import it.unina.picus.stato.api.StatoPubblico.Incidente;
import it.unina.picus.stato.api.StatoPubblico.Intervallo;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.ConfermaDisservizi.Esito;
import it.unina.picus.stato.interno.dominio.FinestraConservazione;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Un episodio per componente dalla conferma del disservizio al primo campione operativo. Un disservizio che si
 * ripresenta poco dopo il ripristino riapre lo stesso episodio, così un servizio che oscilla intorno alla soglia
 * produce un solo episodio con la sua cronologia e i suoi intervalli di disservizio: la durata pubblicata è la loro
 * unione, senza i minuti operativi fra un intervallo e l'altro. Episodi conclusi e aggiornamenti hanno comunque un tetto, per
 * file e risposta pubblica di dimensione limitata.
 */
@Component
@DependsOn("bloccoArchivi")
class RegistroDisservizi {
    private static final Logger LOG = LoggerFactory.getLogger(RegistroDisservizi.class);
    /** Entro questo tempo dal ripristino un nuovo disservizio riapre l'episodio appena concluso. */
    static final Duration RIAPERTURA = Duration.ofMinutes(15);
    /** Episodi conclusi conservati per componente, i più recenti. */
    static final int EPISODI_CONCLUSI = 200;
    /** Aggiornamenti conservati per episodio: il primo e i più recenti. */
    static final int AGGIORNAMENTI = 100;
    /**
     * Intervalli conservati per episodio. Una ricaduta o un cambio di gravità che non ci stanno più proseguono in un
     * episodio nuovo: gli intervalli restano esatti e l'episodio ha dimensione limitata.
     */
    static final int MASSIMO_INTERVALLI = 100;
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
        var intervalli = Stream.concat(intervalli(a).stream(), intervalli(b).stream()).toList();
        return new Incidente(base.id(), base.titolo(), impattoPiuGrave(a.impatto(), b.impatto()), base.componenti(),
                base.iniziatoIl(), null, aggiornamenti, unione(intervalli));
    }

    /**
     * Gli intervalli di disservizio dell'episodio. Un episodio salvato prima che si registrassero dura senza
     * interruzioni da {@code iniziatoIl} a {@code risoltoIl}.
     */
    static List<Intervallo> intervalli(Incidente e) {
        return e.intervalli() != null ? e.intervalli()
                : List.of(new Intervallo(e.iniziatoIl(), e.risoltoIl(), e.impatto()));
    }

    /**
     * Intervalli ordinati; quelli della stessa gravità che si sovrappongono diventano uno solo, e uno aperto copre tutto
     * ciò che viene dopo il suo inizio. Gravità diverse restano separate: la pagina conta i minuti per gravità.
     */
    private static List<Intervallo> unione(List<Intervallo> intervalli) {
        var risultato = new ArrayList<Intervallo>();
        for (var corrente : intervalli.stream().sorted(Comparator.comparing(Intervallo::da)).toList()) {
            if (risultato.isEmpty()) {
                risultato.add(corrente);
                continue;
            }
            var ultimo = risultato.getLast();
            if (!Objects.equals(ultimo.impatto(), corrente.impatto()) || ultimo.a() != null && corrente.da().isAfter(ultimo.a())) {
                risultato.add(corrente);
            } else if (ultimo.a() != null && (corrente.a() == null || corrente.a().isAfter(ultimo.a()))) {
                risultato.set(risultato.size() - 1, new Intervallo(ultimo.da(), corrente.a(), ultimo.impatto()));
            }
        }
        return List.copyOf(risultato);
    }

    private static String impattoPiuGrave(String a, String b) {
        return Impatto.valueOf(a).compareTo(Impatto.valueOf(b)) >= 0 ? a : b;
    }

    /** Disservizi rilevati e se lo storico era leggibile: con l'archivio illeggibile l'elenco è sconosciuto. */
    record Elenco(List<Incidente> incidenti, boolean disponibile) {}

    Elenco elenco() {
        return new Elenco(pubblicati, !file.illeggibile());
    }

    private static boolean valido(Incidente e) {
        return e != null && datiPrincipali(e) && periodoCoerente(e) && unSoloComponente(e)
                && aggiornamentiCompleti(e) && intervalliCoerenti(e);
    }

    private static boolean datiPrincipali(Incidente e) {
        return e.id() != null && e.titolo() != null && impattoNoto(e.impatto());
    }

    private static boolean impattoNoto(String impatto) {
        return impatto != null && IMPATTI.contains(impatto);
    }

    private static boolean periodoCoerente(Incidente e) {
        return e.iniziatoIl() != null && (e.risoltoIl() == null || !e.risoltoIl().isBefore(e.iniziatoIl()));
    }

    private static boolean unSoloComponente(Incidente e) {
        return e.componenti() != null && e.componenti().size() == 1 && e.componenti().getFirst() != null;
    }

    private static boolean aggiornamentiCompleti(Incidente e) {
        return e.aggiornamenti() != null && !e.aggiornamenti().isEmpty() && e.aggiornamenti().stream()
                .allMatch(a -> a != null && a.pubblicatoIl() != null && a.testo() != null);
    }

    /** Gli intervalli mancano negli archivi scritti prima che esistessero, ma se ci sono devono essere completi. */
    private static boolean intervalliCoerenti(Incidente e) {
        return e.intervalli() == null
                || !e.intervalli().isEmpty() && e.intervalli().stream().allMatch(RegistroDisservizi::intervalloCoerente);
    }

    private static boolean intervalloCoerente(Intervallo i) {
        return i != null && i.da() != null && (i.a() == null || !i.a().isBefore(i.da()))
                && (i.impatto() == null || impattoNoto(i.impatto()));
    }

    void rileva(ComponenteMonitorato servizio, Esito esito, Instant quando) {
        var stato = esito.stato();
        var aperto = eventi.stream().filter(e -> e.risoltoIl() == null && e.componenti().contains(servizio.id()))
                .findFirst();
        if (stato == StatoServizio.OPERATIVO) {
            aperto.ifPresent(e -> aggiorna(e, e.impatto(), quando, true, "La sonda ha rilevato il ripristino.", null, null));
            return;
        }
        if (stato != StatoServizio.DEGRADATO && stato != StatoServizio.NON_DISPONIBILE) return;
        String impatto = stato == StatoServizio.DEGRADATO ? "MINORE" : servizio.essenziale() ? "CRITICO" : "RILEVANTE";
        String testo = stato == StatoServizio.DEGRADATO ? "La sonda ha rilevato un rallentamento."
                : "La sonda ha rilevato l’indisponibilità.";
        // La ricaduta comincia al primo campione in disservizio, non alla conferma due campioni dopo.
        Instant inizio = esito.primoDisservizio() != null ? esito.primoDisservizio() : quando;
        var recente = aperto.isPresent() ? Optional.<Incidente>empty() : risoltoDaPoco(servizio.id(), inizio);
        if (recente.isPresent()) {
            var riaperto = recente.get();
            aggiorna(riaperto, impattoPiuGrave(riaperto.impatto(), impatto), quando, false,
                    "Il disservizio si è ripresentato. " + testo, inizio, impatto);
        } else if (aperto.isEmpty()) {
            nuovoEpisodio(servizio, impatto, inizio, quando, testo);
        } else {
            cambiaGravita(servizio, aperto.get(), impatto, quando, testo);
        }
    }

    private void nuovoEpisodio(ComponenteMonitorato servizio, String impatto, Instant inizio, Instant quando,
                               String testo) {
        eventi.add(new Incidente(UUID.randomUUID().toString(), "Disservizio di " + servizio.nome(), impatto,
                List.of(servizio.id()), inizio, null, List.of(new Aggiornamento(quando, testo)),
                List.of(new Intervallo(inizio, null, impatto))));
        modificato = true;
    }

    /**
     * Il campione confermato si confronta con la gravità del tratto in corso, non con l'impatto dell'episodio: un
     * cambio in un verso o nell'altro chiude il tratto e ne apre uno nuovo da questo campione, mentre l'impatto
     * dell'episodio resta il più grave visto. Con l'episodio pieno il disservizio prosegue in un episodio nuovo.
     */
    private void cambiaGravita(ComponenteMonitorato servizio, Incidente aperto, String impatto, Instant quando,
                               String testo) {
        var intervalli = intervalli(aperto);
        if (Objects.equals(intervalli.getLast().impatto(), impatto)) return;
        if (intervalli.size() < MASSIMO_INTERVALLI) {
            aggiorna(aperto, impattoPiuGrave(aperto.impatto(), impatto), quando, false, testo, quando, impatto);
            return;
        }
        aggiorna(aperto, aperto.impatto(), quando, true,
                "La sonda ha rilevato un cambio di gravità: il disservizio prosegue in un nuovo episodio.", null, null);
        nuovoEpisodio(servizio, impatto, quando, quando, testo);
    }

    /**
     * L'ultimo episodio del componente concluso al più {@link #RIAPERTURA} prima dell'inizio della ricaduta, se ha
     * ancora posto per un intervallo.
     */
    private Optional<Incidente> risoltoDaPoco(String componente, Instant inizio) {
        var limite = inizio.minus(RIAPERTURA);
        return eventi.stream().filter(e -> e.risoltoIl() != null && componente(e).equals(componente)
                && !e.risoltoIl().isBefore(limite)).max(Comparator.comparing(Incidente::risoltoIl))
                .filter(e -> intervalli(e).size() < MASSIMO_INTERVALLI);
    }

    /**
     * Aggiunge un aggiornamento all'episodio. Con {@code risolto} chiude l'intervallo in corso. Con {@code apri} si
     * apre da quell'istante un intervallo di gravità {@code impattoIntervallo}: dopo un ripristino è la ricaduta, con
     * un intervallo ancora in corso è un cambio di gravità, che chiude quello precedente.
     */
    private void aggiorna(Incidente evento, String impatto, Instant quando, boolean risolto, String testo,
                          Instant apri, String impattoIntervallo) {
        // Un aggiustamento dell'orologio non può invertire l'ordine degli estremi pubblicati.
        Instant precedente = evento.aggiornamenti().getLast().pubblicatoIl();
        Instant fine = quando.isBefore(precedente) ? precedente : quando;
        var aggiornamenti = new ArrayList<>(evento.aggiornamenti());
        aggiornamenti.add(new Aggiornamento(fine, testo));
        if (aggiornamenti.size() > AGGIORNAMENTI) aggiornamenti.subList(1, aggiornamenti.size() - AGGIORNAMENTI + 1).clear();
        var intervalli = new ArrayList<>(intervalli(evento));
        var ultimo = intervalli.getLast();
        if (risolto && ultimo.a() == null) {
            intervalli.set(intervalli.size() - 1, chiuso(ultimo, fine));
        } else if (apri != null) {
            Instant da;
            if (ultimo.a() == null) {
                da = apri.isBefore(ultimo.da()) ? ultimo.da() : apri;
                intervalli.set(intervalli.size() - 1, chiuso(ultimo, da));
            } else {
                da = apri.isBefore(ultimo.a()) ? ultimo.a() : apri;
            }
            intervalli.add(new Intervallo(da, null, impattoIntervallo));
        }
        eventi.set(eventi.indexOf(evento), new Incidente(evento.id(), evento.titolo(), impatto, evento.componenti(),
                evento.iniziatoIl(), risolto ? fine : null, List.copyOf(aggiornamenti), unione(intervalli)));
        modificato = true;
    }

    private static Intervallo chiuso(Intervallo aperto, Instant fine) {
        return new Intervallo(aperto.da(), fine.isBefore(aperto.da()) ? aperto.da() : fine, aperto.impatto());
    }

    /** Tiene per ogni componente i {@link #EPISODI_CONCLUSI} episodi conclusi più recenti. */
    private boolean limitaConclusi() {
        var perComponente = eventi.stream().filter(e -> e.risoltoIl() != null)
                .collect(Collectors.groupingBy(RegistroDisservizi::componente));
        var esclusi = new HashSet<Incidente>();
        perComponente.forEach((componente, conclusi) -> {
            if (conclusi.size() <= EPISODI_CONCLUSI) return;
            conclusi.stream().sorted(Comparator.comparing(Incidente::risoltoIl).reversed()).skip(EPISODI_CONCLUSI)
                    .forEach(esclusi::add);
            LOG.warn("Disservizi di {}: oltre {} episodi conclusi, tolti i {} più vecchi", componente,
                    EPISODI_CONCLUSI, conclusi.size() - EPISODI_CONCLUSI);
        });
        return eventi.removeIf(esclusi::contains);
    }

    /** Un nuovo avvio conserva gli incidenti aperti. Il primo campione successivo può chiuderli. */
    void pubblica(Instant ora) {
        var dal = FinestraConservazione.inizio(ora);
        modificato |= eventi.removeIf(e -> !conservato(e, dal));
        modificato |= limitaConclusi();
        if (modificato && file.salva(eventi)) modificato = false;
        pubblicati = visibili(ora);
    }
}
