package it.unina.picus.richieste.web;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.RicercaRichieste;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.ParametriElenco;

/**
 * Parametri comuni agli elenchi paginati delle richieste: testo, stato, ordine, pagina e dimensione. Sono tutti
 * facoltativi; un valore non ammesso riceve {@code 400} sul suo campo.
 */
final class RicercaRichiesteJson {

    /** Ordini ammessi: dal più recente oppure in ordine di arrivo. */
    private static final Map<String, Boolean> ORDINI = Map.of("recenti", true, "meno-recenti", false);

    private static final Map<String, StatoRichiesta> STATI = Arrays.stream(StatoRichiesta.values())
            .collect(Collectors.toUnmodifiableMap(stato -> stato.name().toLowerCase(Locale.ROOT),
                    Function.identity()));

    private RicercaRichiesteJson() {
    }

    static RicercaRichieste leggi(String testo, String stato, String ordine, String pagina, String dimensione,
            boolean piuRecentiPerDefault) {
        ParametriElenco parametri = new ParametriElenco();
        String cercato = parametri.testo(testo);
        StatoRichiesta filtroStato = parametri.scelta("stato", stato, STATI);
        Boolean piuRecentiPrima = parametri.scelta("ordine", ordine, ORDINI);
        var paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        return new RicercaRichieste(cercato, filtroStato,
                piuRecentiPrima == null ? piuRecentiPerDefault : piuRecentiPrima, paginazione);
    }
}
