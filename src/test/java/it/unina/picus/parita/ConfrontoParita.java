package it.unina.picus.parita;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Confronta il risultato del servizio con quello del percorso locale e restituisce le differenze: il primo passo
 * diverso con entrambi i valori e l'elenco degli altri, poi segnali e avvisi se differiscono. Prima toglie da entrambi solo le differenze ammesse da CONTRATTI §8 ({@code anagraficaDisponibile},
 * {@code verificaCompletezza}, {@code schedaRegistrata} nelle risposte 409). I file scaricati devono coincidere byte per
 * byte (impronta SHA-256), come chiede §8; il contenuto delle celle resta nel rapporto per capire dove differiscono.
 */
final class ConfrontoParita {

    /** Campi che il servizio può aggiungere alle risposte (CONTRATTI §8). */
    static final Set<String> CAMPI_AMMESSI = Set.of("anagraficaDisponibile", "verificaCompletezza",
            "schedaRegistrata");

    private ConfrontoParita() {
    }

    /**
     * @param locale risultato del percorso locale
     * @param servizio risultato del servizio estratto
     * @return le differenze, una voce per i passi, una per i segnali e una per gli avvisi; vuoto se il servizio è alla
     *         pari
     */
    static List<String> differenze(RisultatoParita locale, RisultatoParita servizio) {
        List<String> passiDiversi = new ArrayList<>();
        ArrayNode passiLocali = locale.passi();
        ArrayNode passiServizio = servizio.passi();
        String primo = null;
        for (int i = 0; i < Math.max(passiLocali.size(), passiServizio.size()); i++) {
            JsonNode atteso = i < passiLocali.size() ? senzaDifferenzeAmmesse(passiLocali.get(i)) : null;
            JsonNode ottenuto = i < passiServizio.size() ? senzaDifferenzeAmmesse(passiServizio.get(i)) : null;
            if (atteso == null || !atteso.equals(ottenuto)) {
                String nome = atteso != null ? atteso.get("passo").stringValue()
                        : ottenuto.get("passo").stringValue();
                passiDiversi.add(nome);
                if (primo == null) {
                    primo = "Primo passo diverso: n. " + (i + 1) + " «" + nome + "»\n--- percorso locale ---\n"
                            + testo(atteso) + "\n--- servizio ---\n" + testo(ottenuto);
                }
            }
        }
        List<String> differenze = new ArrayList<>();
        if (primo != null) {
            differenze.add(primo + "\nPassi diversi (" + passiDiversi.size() + "): " + passiDiversi);
        }
        if (!locale.segnali().equals(servizio.segnali())) {
            differenze.add("Segnali SSE diversi\n--- percorso locale ---\n" + testo(locale.segnali())
                    + "\n--- servizio ---\n" + testo(servizio.segnali()));
        }
        if (!locale.avvisi().equals(servizio.avvisi())) {
            differenze.add("Avvisi del trimestre diversi\n--- percorso locale ---\n" + testo(locale.avvisi())
                    + "\n--- servizio ---\n" + testo(servizio.avvisi()));
        }
        return differenze;
    }

    /**
     * @param nodo passo o parte di un passo
     * @return una copia senza i campi ammessi
     */
    static JsonNode senzaDifferenzeAmmesse(JsonNode nodo) {
        JsonNode copia = nodo.deepCopy();
        togli(copia);
        return copia;
    }

    private static void togli(JsonNode nodo) {
        if (nodo instanceof ObjectNode oggetto) {
            oggetto.remove(CAMPI_AMMESSI);
            oggetto.forEach(ConfrontoParita::togli);
        } else if (nodo instanceof ArrayNode elenco) {
            elenco.forEach(ConfrontoParita::togli);
        }
    }

    private static String testo(JsonNode nodo) {
        return nodo == null ? "(passo assente)" : RisultatoParita.testo(nodo);
    }
}
