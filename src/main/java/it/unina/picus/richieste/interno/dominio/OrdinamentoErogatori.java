package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.Candidato;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Politica d'ordinamento isolata dai comandi e dalla persistenza. */
public final class OrdinamentoErogatori {
    private OrdinamentoErogatori() {}

    /** Interni ed esterni pagati dal Banco competono nello stesso gruppo territoriale. */
    private record Gruppo(AmbitoContatto ambito, boolean opt) {
        Gruppo(ErogatoreCandidato opzione) {
            this(opzione.ambito(), opzione.tipo() == TipoErogatore.OPT);
        }
    }

    /**
     * Confronta tutte le opzioni prima dei filtri di visualizzazione. La scadenza è unica per la lista
     * e non identifica la pratica o l'erogatore a cui appartiene il primo appuntamento.
     *
     * @param opzioni candidati compatibili
     * @param carichi impegni per account all'istante di riferimento
     * @param adesso istante usato per il conteggio
     * @return opzioni in ordine di priorità, con gli eventuali minimi a pari merito
     */
    public static List<Candidato> ordina(List<ErogatoreCandidato> opzioni, Map<UUID, CaricoErogatore> carichi,
            Instant adesso) {
        Map<Gruppo, IntSummaryStatistics> gruppi = new HashMap<>();
        Instant primo = null;
        for (var opzione : opzioni) {
            var carico = carichi.getOrDefault(opzione.accountId(), CaricoErogatore.VUOTO);
            gruppi.computeIfAbsent(new Gruppo(opzione), k -> new IntSummaryStatistics()).accept(carico.confermati());
            Instant inizio = carico.prossimoInizio();
            if (inizio != null && (primo == null || inizio.isBefore(primo))) {
                primo = inizio;
            }
        }
        // All'istante esatto l'appuntamento conta ancora.
        Long attesa = primo == null ? null : Duration.between(adesso, primo).toMillis() + 1;
        return opzioni.stream().map(o -> candidato(o, carichi.getOrDefault(o.accountId(), CaricoErogatore.VUOTO),
                        gruppi.get(new Gruppo(o)), attesa))
                .sorted(Comparator.comparingInt((Candidato c) -> priorita(c.erogatore().ambito()))
                        .thenComparing(c -> c.erogatore().tipo() == TipoErogatore.OPT)
                        .thenComparingInt(Candidato::caricoAppuntamenti)
                        .thenComparing(c -> c.erogatore().nomeVisualizzato(), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(c -> c.erogatore().accountId()))
                .toList();
    }

    private static Candidato candidato(ErogatoreCandidato opzione, CaricoErogatore carico,
            IntSummaryStatistics gruppo, Long attesa) {
        boolean minimo = carico.confermati() == gruppo.getMin() && gruppo.getMin() < gruppo.getMax();
        return new Candidato(opzione, carico.confermati(), carico.daFissare(), minimo, attesa);
    }

    private static int priorita(AmbitoContatto ambito) {
        return switch (ambito) {
            case STESSO_COMUNE -> 0;
            case COMUNE_LIMITROFO -> 1;
            case CENTRO_PICUS_A_DISTANZA -> 2;
        };
    }
}
