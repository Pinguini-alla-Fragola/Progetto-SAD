package it.unina.picus.parita;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Confronta il risultato del servizio con quello del percorso locale e fallisce al primo passo diverso, mostrando
 * entrambi i valori. Prima toglie da entrambi solo le differenze ammesse da CONTRATTI §8 ({@code anagraficaDisponibile},
 * {@code verificaCompletezza}, {@code schedaRegistrata} nelle risposte 409) e l'impronta dei file scaricati, che è solo
 * informativa: dei file conta il contenuto.
 */
final class ConfrontoParita {

    /** Campi che il servizio può aggiungere alle risposte (CONTRATTI §8). */
    static final Set<String> CAMPI_AMMESSI = Set.of("anagraficaDisponibile", "verificaCompletezza",
            "schedaRegistrata");
    private static final String IMPRONTA = "impronta";

    private ConfrontoParita() {
    }

    /**
     * @param locale risultato del percorso locale
     * @param servizio risultato del servizio estratto
     * @throws AssertionError al primo passo diverso, o se segnali e avvisi differiscono
     */
    static void verifica(RisultatoParita locale, RisultatoParita servizio) {
        List<String> differenze = new ArrayList<>();
        ArrayNode passiLocali = locale.passi();
        ArrayNode passiServizio = servizio.passi();
        String primo = null;
        for (int i = 0; i < Math.max(passiLocali.size(), passiServizio.size()); i++) {
            JsonNode atteso = i < passiLocali.size() ? senzaDifferenzeAmmesse(passiLocali.get(i)) : null;
            JsonNode ottenuto = i < passiServizio.size() ? senzaDifferenzeAmmesse(passiServizio.get(i)) : null;
            if (atteso == null || !atteso.equals(ottenuto)) {
                String nome = atteso != null ? atteso.get("passo").stringValue()
                        : ottenuto.get("passo").stringValue();
                differenze.add(nome);
                if (primo == null) {
                    primo = "Primo passo diverso: n. " + (i + 1) + " «" + nome + "»\n--- percorso locale ---\n"
                            + testo(atteso) + "\n--- servizio ---\n" + testo(ottenuto);
                }
            }
        }
        StringBuilder rapporto = new StringBuilder();
        if (primo != null) {
            rapporto.append(primo).append("\nPassi diversi (").append(differenze.size()).append("): ")
                    .append(differenze).append('\n');
        }
        if (!locale.segnali().equals(servizio.segnali())) {
            rapporto.append("Segnali SSE diversi\n--- percorso locale ---\n").append(testo(locale.segnali()))
                    .append("\n--- servizio ---\n").append(testo(servizio.segnali())).append('\n');
        }
        if (!locale.avvisi().equals(servizio.avvisi())) {
            rapporto.append("Avvisi del trimestre diversi\n--- percorso locale ---\n").append(testo(locale.avvisi()))
                    .append("\n--- servizio ---\n").append(testo(servizio.avvisi())).append('\n');
        }
        if (!rapporto.isEmpty()) {
            throw new AssertionError("Il servizio non è alla pari con il percorso locale (file in "
                    + RisultatoParita.CARTELLA.toAbsolutePath() + ")\n" + rapporto);
        }
    }

    /**
     * @param nodo passo o parte di un passo
     * @return una copia senza i campi ammessi e senza l'impronta dei file
     */
    static JsonNode senzaDifferenzeAmmesse(JsonNode nodo) {
        JsonNode copia = nodo.deepCopy();
        togli(copia);
        return copia;
    }

    private static void togli(JsonNode nodo) {
        if (nodo instanceof ObjectNode oggetto) {
            oggetto.remove(CAMPI_AMMESSI);
            oggetto.remove(IMPRONTA);
            oggetto.forEach(ConfrontoParita::togli);
        } else if (nodo instanceof ArrayNode elenco) {
            elenco.forEach(ConfrontoParita::togli);
        }
    }

    private static String testo(JsonNode nodo) {
        return nodo == null ? "(passo assente)" : RisultatoParita.testo(nodo);
    }
}
