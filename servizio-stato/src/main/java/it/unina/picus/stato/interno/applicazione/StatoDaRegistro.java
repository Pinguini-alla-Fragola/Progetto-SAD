package it.unina.picus.stato.interno.applicazione;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import it.unina.picus.stato.api.FonteStato;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.StatoPubblico.Incidente;
import it.unina.picus.stato.api.StatoPubblico.RiepilogoStato;
import it.unina.picus.stato.api.StatoPubblico.StatoComponente;
import it.unina.picus.stato.api.StatoPubblico.StatoServizio;
import it.unina.picus.stato.interno.dominio.AggregazioneStato;
import it.unina.picus.stato.interno.dominio.AggregazioneStato.Valutazione;
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.ConfermaDisservizi;
import it.unina.picus.stato.interno.dominio.Manutenzione;

/**
 * Pubblica l'ultimo ciclo completo. Le richieste dei visitatori non aprono connessioni ai servizi monitorati.
 * Incidenti e manutenzioni si leggono a ogni richiesta, così compaiono subito e una manutenzione inizia e finisce
 * all'ora prevista senza attendere il ciclo di rilevazione successivo.
 */
@Component
class StatoDaRegistro implements FonteStato {
    private final ProprietaStato proprieta;
    private final SondaDisponibilita sonda;
    private final ArchivioGiornaliero archivio;
    private final RegistroIncidenti incidenti;
    private final RegistroManutenzioni manutenzioni;
    private final RegistroDisservizi disservizi;
    private final Map<String, ConfermaDisservizi> conferme = new HashMap<>();
    /** Assente prima del primo ciclo di rilevazione. */
    private volatile Fotografia ultima;

    StatoDaRegistro(ProprietaStato proprieta, SondaDisponibilita sonda, ArchivioGiornaliero archivio,
                    RegistroIncidenti incidenti, RegistroManutenzioni manutenzioni, RegistroDisservizi disservizi) {
        this.proprieta = proprieta;
        this.sonda = sonda;
        this.archivio = archivio;
        this.incidenti = incidenti;
        this.manutenzioni = manutenzioni;
        this.disservizi = disservizi;
    }

    /** Interroga una sola volta gli endpoint condivisi e registra il campione nel suo giorno civile italiano. */
    @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    void aggiorna() throws InterruptedException {
        var letture = new HashMap<URI, Lettura>();
        var rilevati = new ArrayList<Rilevato>();
        var attivi = proprieta.componenti().stream().map(ComponenteMonitorato::id).toList();
        archivio.limita(Instant.now().atZone(Manutenzione.FUSO).toLocalDate(), attivi);
        for (var servizio : proprieta.componenti()) {
            Lettura lettura = letture.get(servizio.urlHealth());
            if (lettura == null) {
                lettura = new Lettura(sonda.misura(servizio.urlHealth()), Instant.now());
                letture.put(servizio.urlHealth(), lettura);
            }
            // Le finestre si leggono all'istante della misura, completata la sonda: una manutenzione pubblicata
            // mentre si attendeva la risposta vale per il campione. Il fermo previsto non è un disservizio.
            var inManutenzione = manutenzioni.elenco(lettura.quando()).inCorso();
            var campione = inManutenzione.contains(servizio.id()) ? StatoServizio.IN_MANUTENZIONE : lettura.stato();
            var conferma = conferme.computeIfAbsent(servizio.id(), id -> new ConfermaDisservizi());
            var confermato = conferma.osserva(campione);
            var giorni = archivio.registra(servizio.id(), lettura.quando().atZone(Manutenzione.FUSO).toLocalDate(),
                    confermato);
            disservizi.rileva(servizio, confermato, lettura.quando());
            rilevati.add(new Rilevato(servizio, lettura.stato(), lettura.quando(), giorni));
        }
        Instant fine = Instant.now();
        Instant dal = fine.atZone(Manutenzione.FUSO).toLocalDate().minusDays(89).atStartOfDay(Manutenzione.FUSO)
                .toInstant();
        disservizi.pubblica(dal, attivi);
        ultima = new Fotografia(fine, fine.plus(proprieta.validita()), List.copyOf(rilevati));
        archivio.salva();
    }

    @Override
    public StatoPubblico corrente() {
        var ora = Instant.now();
        var foto = ultima;
        var elencoIncidenti = incidenti.elenco();
        var elencoDisservizi = disservizi.elenco();
        boolean incidentiLeggibili = elencoIncidenti.disponibile() && elencoDisservizi.disponibile();
        var elencoManutenzioni = manutenzioni.elenco(ora);
        boolean scaduta = foto == null || ora.isAfter(foto.validoFinoA());
        var componenti = componenti(foto, scaduta, elencoManutenzioni.inCorso());
        var riepilogo = scaduta ? RiepilogoStato.RILEVAZIONE_SCADUTA : AggregazioneStato.riepilogo(
                componenti.stream().map(c -> new Valutazione(c.stato(), essenziale(c.id()))).toList());
        return new StatoPubblico(riepilogo, foto == null ? null : foto.ultimaRilevazione(),
                foto == null ? null : foto.validoFinoA(), componenti,
                eventi(elencoDisservizi, elencoIncidenti, incidentiLeggibili), incidentiLeggibili,
                elencoManutenzioni.manutenzioni(), elencoManutenzioni.disponibile());
    }

    /**
     * Incidenti del team e disservizi rilevati dalle sonde, dal più recente. Se uno dei due archivi non è leggibile
     * l'elenco è sconosciuto, non vuoto: lo dichiara {@code incidentiDisponibili}.
     */
    private static List<Incidente> eventi(RegistroDisservizi.Elenco rilevati, RegistroIncidenti.ElencoPubblico team,
                                          boolean leggibili) {
        if (!leggibili) return List.of();
        return Stream.concat(rilevati.incidenti().stream(), team.incidenti().stream())
                .sorted(Comparator.comparing(Incidente::iniziatoIl).reversed()).toList();
    }

    /** Con una rilevazione scaduta nessuno stato è affidabile; altrimenti i servizi in manutenzione lo dicono. */
    private List<StatoComponente> componenti(Fotografia foto, boolean scaduta, Set<String> inManutenzione) {
        if (foto == null) {
            return proprieta.componenti().stream()
                    .map(c -> new StatoComponente(c.id(), c.nome(), StatoServizio.SCONOSCIUTO, null)).toList();
        }
        return foto.componenti().stream().map(r -> {
            var stato = scaduta ? StatoServizio.SCONOSCIUTO
                    : inManutenzione.contains(r.componente().id()) ? StatoServizio.IN_MANUTENZIONE : r.stato();
            return new StatoComponente(r.componente().id(), r.componente().nome(), stato, r.rilevatoIl(), r.giorni());
        }).toList();
    }

    private boolean essenziale(String id) {
        return proprieta.componenti().stream().anyMatch(c -> c.id().equals(id) && c.essenziale());
    }

    private record Lettura(StatoServizio stato, Instant quando) {}

    private record Rilevato(ComponenteMonitorato componente, StatoServizio stato, Instant rilevatoIl,
                            Map<LocalDate, StatoServizio> giorni) {}

    private record Fotografia(Instant ultimaRilevazione, Instant validoFinoA, List<Rilevato> componenti) {}
}
