package it.unina.picus.richieste.web;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.shared.OraDiRoma;

/**
 * Contatti di una pratica come li mostra al Banco la pagina della richiesta: la riga riassuntiva del riepilogo e lo
 * storico del pannello laterale, dal contatto più recente. Il riassunto conta ogni erogatore una volta, con l'esito
 * del suo ultimo contatto, come l'elenco degli erogatori compatibili.
 *
 * @param voci contatti dal più recente
 * @param erogatori erogatori contattati almeno una volta
 * @param conteggi quanti erogatori per esito dell'ultimo contatto, nell'ordine in cui la riga li mostra
 */
public record StoricoContattiVista(List<Voce> voci, int erogatori, List<Conteggio> conteggi) {

    /** Nome mostrato al posto di un account non più risolto. */
    static final String EROGATORE_NON_RISOLTO = "Erogatore";

    private static final DateTimeFormatter GIORNO = DateTimeFormatter.ofPattern("d MMM 'alle' HH:mm", Locale.ITALIAN)
            .withZone(OraDiRoma.FUSO);
    private static final Map<EsitoContatto, String[]> NOMI = new EnumMap<>(Map.of(
            EsitoContatto.IN_ATTESA, new String[] {"in attesa", "in attesa"},
            EsitoContatto.DISPONIBILE, new String[] {"disponibile", "disponibili"},
            EsitoContatto.NON_DISPONIBILE, new String[] {"non disponibile", "non disponibili"},
            EsitoContatto.RITIRATO, new String[] {"ritirata", "ritirate"}));
    private static final Map<EsitoContatto, String> ESITI = new EnumMap<>(Map.of(
            EsitoContatto.IN_ATTESA, "In attesa di risposta",
            EsitoContatto.DISPONIBILE, "Disponibile",
            EsitoContatto.NON_DISPONIBILE, "Non disponibile",
            EsitoContatto.RITIRATO, "Richiesta ritirata"));

    /**
     * Un contatto dello storico.
     *
     * @param erogatore nome visualizzato dell'erogatore
     * @param esito esito del contatto, che dà il colore del punto
     * @param chiesta quando è partita la richiesta di disponibilità, a Roma
     * @param testoEsito esito a parole
     * @param inviatoIl istante dell'invio, per dire da quanto aspetta un contatto in attesa
     */
    public record Voce(String erogatore, EsitoContatto esito, String chiesta, String testoEsito, Instant inviatoIl) {}

    /**
     * Erogatori con lo stesso esito dell'ultimo contatto.
     *
     * @param esito esito comune
     * @param quanti erogatori con quell'esito
     * @param testo per esempio «2 non disponibili»
     */
    public record Conteggio(EsitoContatto esito, int quanti, String testo) {}

    /**
     * Costruisce la vista dei contatti.
     *
     * @param contatti contatti della pratica in ordine di invio
     * @param nomi nomi visualizzati degli erogatori; un account non risolto diventa «Erogatore»
     * @return storico e riassunto, vuoti se non ci sono contatti
     */
    static StoricoContattiVista di(List<ContattoDisponibilita> contatti, Map<UUID, String> nomi) {
        Map<String, EsitoContatto> ultimi = new LinkedHashMap<>();
        List<Voce> voci = new ArrayList<>();
        for (ContattoDisponibilita contatto : contatti) {
            ultimi.put(contatto.erogatoreId() + "|" + contatto.ambito(), contatto.esito());
            voci.addFirst(new Voce(nomi.getOrDefault(contatto.erogatoreId(), EROGATORE_NON_RISOLTO), contatto.esito(),
                    "Chiesta il " + GIORNO.format(contatto.inviatoIl()), ESITI.get(contatto.esito()),
                    contatto.inviatoIl()));
        }
        Map<EsitoContatto, Integer> perEsito = new EnumMap<>(EsitoContatto.class);
        ultimi.values().forEach(esito -> perEsito.merge(esito, 1, Integer::sum));
        List<Conteggio> conteggi = perEsito.entrySet().stream()
                .map(voce -> new Conteggio(voce.getKey(), voce.getValue(), voce.getValue() + " "
                        + NOMI.get(voce.getKey())[voce.getValue() == 1 ? 0 : 1]))
                .toList();
        return new StoricoContattiVista(List.copyOf(voci), ultimi.size(), conteggi);
    }

    /**
     * Quanti erogatori hanno l'esito indicato nel loro ultimo contatto: i riquadri della scheda di Creata e Presa in
     * carico, che mostrano anche gli esiti a zero.
     *
     * @param esito nome dell'esito, per esempio {@code DISPONIBILE}
     * @return erogatori con quell'esito, anche 0
     * @throws IllegalArgumentException se l'esito non esiste
     */
    public int erogatoriCon(String esito) {
        EsitoContatto cercato = EsitoContatto.valueOf(esito);
        return conteggi.stream().filter(conteggio -> conteggio.esito() == cercato).mapToInt(Conteggio::quanti).sum();
    }

    /** {@return «1 erogatore contattato» o «N erogatori contattati»} */
    public String titolo() {
        return erogatori == 1 ? "1 erogatore contattato" : erogatori + " erogatori contattati";
    }
}
