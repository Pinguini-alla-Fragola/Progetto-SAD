package it.unina.picus.stato.interno.applicazione;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import it.unina.picus.stato.interno.dominio.ComponenteMonitorato;
import it.unina.picus.stato.interno.dominio.ConfermaDisservizi;

/** Pubblica l'ultimo ciclo completo. Le richieste dei visitatori non aprono connessioni ai servizi monitorati. */
@Component
class StatoDaRegistro implements FonteStato {
    private static final ZoneId ZONA = ZoneId.of("Europe/Rome");
    private final ProprietaStato proprieta;
    private final SondaDisponibilita sonda;
    private final ArchivioGiornaliero archivio;
    private final RegistroIncidenti incidenti;
    private final RegistroDisservizi disservizi;
    private final CalendarioManutenzioni manutenzioni;
    private final Map<String, ConfermaDisservizi> conferme = new HashMap<>();
    private volatile StatoPubblico ultimo;

    StatoDaRegistro(ProprietaStato proprieta, SondaDisponibilita sonda, ArchivioGiornaliero archivio,
                    RegistroIncidenti incidenti, RegistroDisservizi disservizi, CalendarioManutenzioni manutenzioni) {
        this.proprieta = proprieta;
        this.sonda = sonda;
        this.archivio = archivio;
        this.incidenti = incidenti;
        this.disservizi = disservizi;
        this.manutenzioni = manutenzioni;
        var iniziali = proprieta.componenti().stream()
                .map(c -> new StatoComponente(c.id(), c.nome(), StatoServizio.SCONOSCIUTO, null)).toList();
        ultimo = new StatoPubblico(RiepilogoStato.RILEVAZIONE_SCADUTA, null, null, iniziali, List.of(), List.of());
    }

    /** Interroga una sola volta gli endpoint condivisi e registra il campione nel suo giorno civile italiano. */
    @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    void aggiorna() throws InterruptedException {
        var letture = new HashMap<URI, Lettura>();
        var componenti = new ArrayList<StatoComponente>();
        var attivi = proprieta.componenti().stream().map(ComponenteMonitorato::id).toList();
        archivio.limita(Instant.now().atZone(ZONA).toLocalDate(), attivi);
        RiepilogoStato riepilogo = RiepilogoStato.OPERATIVO;
        for (var servizio : proprieta.componenti()) {
            Lettura lettura = letture.get(servizio.urlHealth());
            if (lettura == null) {
                lettura = new Lettura(sonda.misura(servizio.urlHealth()), Instant.now());
                letture.put(servizio.urlHealth(), lettura);
            }
            var conferma = conferme.computeIfAbsent(servizio.id(), id -> new ConfermaDisservizi());
            var statoConfermato = conferma.osserva(lettura.stato());
            var giorni = archivio.registra(servizio.id(), lettura.quando().atZone(ZONA).toLocalDate(), statoConfermato);
            disservizi.rileva(servizio, statoConfermato, lettura.quando());
            componenti.add(new StatoComponente(servizio.id(), servizio.nome(), lettura.stato(), lettura.quando(), giorni));
            riepilogo = aggrega(riepilogo, lettura.stato(), servizio.essenziale());
        }
        Instant fine = Instant.now();
        Instant dal = fine.atZone(ZONA).toLocalDate().minusDays(89).atStartOfDay(ZONA).toInstant();
        ultimo = new StatoPubblico(riepilogo, fine, fine.plus(proprieta.validita()), List.copyOf(componenti),
                disservizi.pubblica(dal, attivi), manutenzioni.pubblica(fine, dal, attivi));
        archivio.salva();
    }

    private static RiepilogoStato aggrega(RiepilogoStato attuale, StatoServizio stato, boolean essenziale) {
        if (attuale == RiepilogoStato.INTERRUZIONE) return attuale;
        if (stato == StatoServizio.NON_DISPONIBILE) {
            return essenziale ? RiepilogoStato.INTERRUZIONE : RiepilogoStato.GUASTO_PARZIALE;
        }
        if (stato == StatoServizio.DEGRADATO && attuale == RiepilogoStato.OPERATIVO) return RiepilogoStato.DEGRADATO;
        return attuale;
    }

    /** Gli incidenti pubblicati dal team compaiono subito, senza attendere la sonda. */
    @Override
    public StatoPubblico corrente() {
        var dati = ultimo;
        var elenco = incidenti.elenco();
        var eventi = elenco.disponibile()
                ? Stream.concat(dati.incidenti().stream(), elenco.incidenti().stream())
                        .sorted(Comparator.comparing(Incidente::iniziatoIl).reversed()).toList()
                : List.<Incidente>of();
        if (dati.validoFinoA() == null || !Instant.now().isAfter(dati.validoFinoA())) {
            return new StatoPubblico(dati.riepilogo(), dati.ultimaRilevazione(), dati.validoFinoA(),
                    dati.componenti(), eventi, elenco.disponibile(), dati.manutenzioni());
        }
        var scaduti = dati.componenti().stream().map(c -> new StatoComponente(
                c.id(), c.nome(), StatoServizio.SCONOSCIUTO, c.rilevatoIl(), c.giorni())).toList();
        return new StatoPubblico(RiepilogoStato.RILEVAZIONE_SCADUTA, dati.ultimaRilevazione(), dati.validoFinoA(),
                scaduti, eventi, elenco.disponibile(), dati.manutenzioni());
    }

    private record Lettura(StatoServizio stato, Instant quando) {}
}
