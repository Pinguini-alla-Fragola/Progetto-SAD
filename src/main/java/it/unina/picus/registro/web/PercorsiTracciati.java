package it.unina.picus.registro.web;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher.MatchResult;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.GruppoOperazioni;
import it.unina.picus.shared.OperazioneTracciata;
import it.unina.picus.shared.OperazioniTracciate;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Comandi tracciati dichiarati dai moduli, pronti per riconoscere una richiesta e per descrivere le operazioni al
 * Banco. All'avvio controlla le dichiarazioni: lo stesso comando dichiarato due volte, o lo stesso codice con nomi o
 * gruppi diversi, ferma l'applicazione.
 */
@Component
class PercorsiTracciati {

    private final Map<HttpMethod, List<Percorso>> perMetodo = new HashMap<>();
    private final Map<String, OperazioneTracciata> perCodice = new HashMap<>();

    @Autowired
    PercorsiTracciati(ObjectProvider<OperazioniTracciate> moduli) {
        this(moduli.orderedStream().flatMap(modulo -> modulo.operazioni().stream()).toList());
    }

    PercorsiTracciati(List<OperazioneTracciata> operazioni) {
        Set<String> comandi = new HashSet<>();
        for (OperazioneTracciata operazione : operazioni) {
            if (!comandi.add(operazione.metodo().name() + " " + operazione.percorso())) {
                throw new IllegalStateException("Comando tracciato due volte: " + operazione.metodo().name() + " "
                        + operazione.percorso());
            }
            OperazioneTracciata stessoCodice = perCodice.putIfAbsent(operazione.codice(), operazione);
            if (stessoCodice != null && (!stessoCodice.etichetta().equals(operazione.etichetta())
                    || stessoCodice.gruppo() != operazione.gruppo())) {
                throw new IllegalStateException("Operazione " + operazione.codice() + " con nomi o gruppi diversi");
            }
            perMetodo.computeIfAbsent(operazione.metodo(), metodo -> new ArrayList<>()).add(new Percorso(operazione,
                    PathPatternRequestMatcher.withDefaults().matcher(operazione.metodo(), operazione.percorso())));
        }
    }

    /**
     * Dice in fretta se una richiesta può essere un comando tracciato, prima di confrontarne il percorso.
     *
     * @param metodo metodo HTTP della richiesta
     * @return {@code true} se almeno un comando tracciato usa quel metodo
     */
    boolean usa(String metodo) {
        return perMetodo.containsKey(HttpMethod.valueOf(metodo));
    }

    /**
     * Riconosce il comando tracciato della richiesta.
     *
     * @param request richiesta HTTP
     * @return comando con l'eventuale identificativo della risorsa; vuoto se la richiesta non è tracciata
     */
    Optional<ComandoRiconosciuto> riconosci(HttpServletRequest request) {
        for (Percorso percorso : perMetodo.getOrDefault(HttpMethod.valueOf(request.getMethod()), List.of())) {
            MatchResult esito = percorso.confronto().matcher(request);
            if (esito.isMatch()) {
                OperazioneTracciata operazione = percorso.operazione();
                String risorsa = operazione.risorsa() == null ? null : esito.getVariables().get(operazione.risorsa());
                return Optional.of(new ComandoRiconosciuto(operazione, risorsa));
            }
        }
        return Optional.empty();
    }

    /**
     * Operazione dichiarata con il codice indicato.
     *
     * @param codice codice dell'operazione
     * @return operazione; vuota per un codice che nessun modulo dichiara più
     */
    Optional<OperazioneTracciata> operazione(String codice) {
        return Optional.ofNullable(perCodice.get(codice));
    }

    /** @return una operazione per codice, divise per gruppo nell'ordine dei gruppi e ordinate per nome */
    Map<GruppoOperazioni, List<OperazioneTracciata>> catalogo() {
        return perCodice.values().stream()
                .sorted(Comparator.comparing(OperazioneTracciata::etichetta, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.groupingBy(OperazioneTracciata::gruppo,
                        () -> new EnumMap<>(GruppoOperazioni.class), Collectors.toList()));
    }

    /**
     * Codici delle operazioni di un gruppo.
     *
     * @param gruppo gruppo delle operazioni
     * @return codici, eventualmente nessuno
     */
    Set<String> codici(GruppoOperazioni gruppo) {
        return perCodice.values().stream().filter(operazione -> operazione.gruppo() == gruppo)
                .map(OperazioneTracciata::codice)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** @return codici di tutte le operazioni dichiarate */
    Set<String> codici() {
        return Set.copyOf(perCodice.keySet());
    }

    private record Percorso(OperazioneTracciata operazione, PathPatternRequestMatcher confronto) {
    }

    /**
     * Richiesta riconosciuta come comando tracciato.
     *
     * @param operazione operazione dichiarata
     * @param risorsa identificativo della risorsa letto dal percorso; {@code null} se non previsto
     */
    record ComandoRiconosciuto(OperazioneTracciata operazione, String risorsa) {
    }
}
