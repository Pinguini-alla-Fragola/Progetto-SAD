package it.unina.picus.parita;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Rende confrontabili i risultati dei due percorsi. Gli account dello scenario diventano nomi stabili
 * ({@code banco}, {@code operatore1}…), gli altri identificativi {@code <id-N>} nell'ordine in cui compaiono e gli
 * istanti generati durante la prova {@code <istante>}. Le date di calendario e gli istanti scelti dallo scenario restano
 * come sono; le chiavi degli oggetti JSON si ordinano.
 */
final class NormalizzatoreParita {

    /** Segnaposto di un istante generato durante la prova. */
    static final String ISTANTE = "<istante>";

    private static final Pattern IDENTIFICATIVO = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern ISTANTE_ISO = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?(Z|[+-]\\d{2}:\\d{2})?");
    private static final JsonNodeFactory NODI = JsonNodeFactory.instance;

    private final Map<UUID, String> nomi = new LinkedHashMap<>();
    private final Set<String> valoriDelloScenario = new HashSet<>();
    private int generati;

    /**
     * Dà un nome stabile a un account dello scenario.
     *
     * @param id account
     * @param nome nome con cui compare nei risultati
     */
    void nomina(UUID id, String nome) {
        nomi.put(id, nome);
    }

    /**
     * Un valore scelto dallo scenario che sembra un istante ma non va sostituito, come la scadenza delle rettifiche.
     *
     * @param valore testo da conservare
     */
    void conserva(String valore) {
        valoriDelloScenario.add(valore);
    }

    /**
     * @param id identificativo, anche {@code null}
     * @return il nome dell'account dello scenario o {@code <id-N>}; {@code null} se manca
     */
    String id(UUID id) {
        if (id == null) {
            return null;
        }
        return nomi.computeIfAbsent(id, nuovo -> "<id-" + (++generati) + ">");
    }

    /**
     * @param valore testo di una risposta, di un percorso o di una cella
     * @return il testo con identificativi e istanti generati sostituiti
     */
    String testo(String valore) {
        if (valore == null || valoriDelloScenario.contains(valore)) {
            return valore;
        }
        if (ISTANTE_ISO.matcher(valore.strip()).matches()) {
            return ISTANTE;
        }
        Matcher trovati = IDENTIFICATIVO.matcher(valore);
        StringBuilder risultato = new StringBuilder();
        while (trovati.find()) {
            trovati.appendReplacement(risultato,
                    Matcher.quoteReplacement(id(UUID.fromString(trovati.group().toLowerCase()))));
        }
        trovati.appendTail(risultato);
        return risultato.toString();
    }

    /**
     * @param nodo albero JSON letto da una risposta
     * @return una copia normalizzata, con le chiavi degli oggetti in ordine alfabetico
     */
    JsonNode json(JsonNode nodo) {
        if (nodo == null) {
            return NODI.nullNode();
        }
        if (nodo.isObject()) {
            Map<String, JsonNode> ordinati = new TreeMap<>();
            for (Map.Entry<String, JsonNode> campo : nodo.properties()) {
                ordinati.put(testo(campo.getKey()), json(campo.getValue()));
            }
            ObjectNode copia = NODI.objectNode();
            ordinati.forEach(copia::set);
            return copia;
        }
        if (nodo.isArray()) {
            ArrayNode copia = NODI.arrayNode();
            for (JsonNode elemento : nodo) {
                copia.add(json(elemento));
            }
            return copia;
        }
        if (nodo.isString()) {
            return NODI.stringNode(testo(nodo.stringValue()));
        }
        return nodo.deepCopy();
    }

    /**
     * @param identificativi account o altre risorse
     * @return i nomi normalizzati, in ordine alfabetico
     */
    List<String> idOrdinati(Iterable<UUID> identificativi) {
        List<String> risultato = new ArrayList<>();
        identificativi.forEach(id -> risultato.add(id(id)));
        risultato.sort(null);
        return risultato;
    }
}
