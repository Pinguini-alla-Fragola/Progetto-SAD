package it.unina.picus.agenti.interno.applicazione;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.shared.RicercaTestuale;

/**
 * Schema JSON degli argomenti di uno strumento: un oggetto con proprietà semplici e nessuna proprietà in più. Le
 * descrizioni sono per il modello, quindi dicono cosa passare e in che forma.
 */
public final class SchemaArgomenti {

    private static final String TIPO = "type";
    private static final String DESCRIZIONE = "description";

    private final Map<String, Object> proprieta = new LinkedHashMap<>();
    private final List<String> obbligatori = new ArrayList<>();

    private SchemaArgomenti() {
    }

    /** @return uno schema senza argomenti, da completare */
    public static SchemaArgomenti oggetto() {
        return new SchemaArgomenti();
    }

    /**
     * @param nome nome dell'argomento
     * @param descrizione cosa passare
     * @param obbligatorio se va sempre passato
     * @return questo schema
     */
    public SchemaArgomenti testo(String nome, String descrizione, boolean obbligatorio) {
        return aggiungi(nome, Map.of(TIPO, "string", DESCRIZIONE, descrizione), obbligatorio);
    }

    /**
     * Descrive lo stesso filtro facoltativo letto da {@link ArgomentiStrumento#ricerca(String)}.
     *
     * @param nome nome dell'argomento
     * @param descrizione campi in cui cercare
     * @return questo schema
     */
    public SchemaArgomenti ricerca(String nome, String descrizione) {
        String limiti = " Al massimo " + RicercaTestuale.PAROLE_MASSIME
                + " parole diverse, senza caratteri di controllo.";
        return aggiungi(nome, Map.of(TIPO, "string", DESCRIZIONE, descrizione + limiti,
                "maxLength", ParametriElenco.LUNGHEZZA_MASSIMA_TESTO), false);
    }

    /**
     * @param nome nome dell'argomento
     * @param descrizione quale identificativo passare
     * @param obbligatorio se va sempre passato
     * @return questo schema
     */
    public SchemaArgomenti identificativo(String nome, String descrizione, boolean obbligatorio) {
        return aggiungi(nome, Map.of(TIPO, "string", "format", "uuid", DESCRIZIONE, descrizione), obbligatorio);
    }

    /**
     * @param nome nome dell'argomento
     * @param descrizione cosa indica
     * @param minimo valore minimo
     * @param massimo valore massimo
     * @return questo schema, con l'argomento facoltativo
     */
    public SchemaArgomenti intero(String nome, String descrizione, int minimo, int massimo) {
        return aggiungi(nome, Map.of(TIPO, "integer", "minimum", minimo, "maximum", massimo, DESCRIZIONE,
                descrizione), false);
    }

    /**
     * @param nome nome dell'argomento
     * @param descrizione cosa sceglie
     * @param valori valori ammessi
     * @param obbligatorio se va sempre passato
     * @return questo schema
     */
    public SchemaArgomenti scelta(String nome, String descrizione, Collection<String> valori, boolean obbligatorio) {
        return aggiungi(nome, Map.of(TIPO, "string", "enum", List.copyOf(valori), DESCRIZIONE, descrizione),
                obbligatorio);
    }

    /**
     * @param nome nome dell'argomento
     * @param descrizione quale data passare
     * @param obbligatorio se va sempre passato
     * @return questo schema
     */
    public SchemaArgomenti data(String nome, String descrizione, boolean obbligatorio) {
        return aggiungi(nome, Map.of(TIPO, "string", "format", "date", DESCRIZIONE, descrizione), obbligatorio);
    }

    /**
     * @param nome nome dell'argomento
     * @param descrizione cosa attiva
     * @return questo schema, con l'argomento facoltativo
     */
    public SchemaArgomenti vero(String nome, String descrizione) {
        return aggiungi(nome, Map.of(TIPO, "boolean", DESCRIZIONE, descrizione), false);
    }

    /** @return lo schema JSON */
    public Map<String, Object> mappa() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put(TIPO, "object");
        schema.put("properties", Collections.unmodifiableMap(new LinkedHashMap<>(proprieta)));
        if (!obbligatori.isEmpty()) {
            schema.put("required", List.copyOf(obbligatori));
        }
        schema.put("additionalProperties", false);
        return Collections.unmodifiableMap(schema);
    }

    private SchemaArgomenti aggiungi(String nome, Map<String, Object> definizione, boolean obbligatorio) {
        if (proprieta.putIfAbsent(nome, definizione) != null) {
            throw new IllegalArgumentException("Argomento dichiarato due volte: " + nome);
        }
        if (obbligatorio) {
            obbligatori.add(nome);
        }
        return this;
    }
}
