package it.unina.picus.parita;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Risultato normalizzato di un'esecuzione dello scenario: i passi in ordine ({@code passo}, {@code attore},
 * {@code metodo}, {@code percorso}, {@code stato}, intestazioni rilevanti e corpo), i segnali SSE consegnati e gli
 * avvisi del trimestre registrati in {@code comunicazioni_avvisi_operativi}. Si scrive e si rilegge in JSON, così il
 * percorso remoto si confronta con il file del percorso locale.
 */
final class RisultatoParita {

    /** Cartella dei risultati, dentro {@code target} del modulo. */
    static final Path CARTELLA = Path.of("target", "parita");
    /** Risultato del percorso locale, scritto da {@link ParitaLocaleTest}. */
    static final Path LOCALE = CARTELLA.resolve("locale.json");
    /** Risultato del servizio estratto, scritto da {@link ParitaServizioTest}. */
    static final Path SERVIZIO = CARTELLA.resolve("servizio.json");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ObjectNode radice;

    private RisultatoParita(ObjectNode radice) {
        this.radice = radice;
    }

    /** {@return un risultato vuoto} */
    static RisultatoParita nuovo() {
        ObjectNode radice = JsonNodeFactory.instance.objectNode();
        radice.putArray("passi");
        radice.putArray("segnali");
        radice.putArray("avvisi");
        return new RisultatoParita(radice);
    }

    /**
     * @param file risultato scritto da un'esecuzione precedente
     * @return il risultato letto
     */
    static RisultatoParita leggi(Path file) {
        return new RisultatoParita((ObjectNode) JSON.readTree(file));
    }

    /**
     * Aggiunge un passo in fondo.
     *
     * @param passo passo eseguito, già normalizzato
     */
    void aggiungiPasso(ObjectNode passo) {
        passi().add(passo);
    }

    /**
     * Chiude il risultato con segnali e avvisi.
     *
     * @param segnali segnali consegnati, normalizzati e ordinati
     * @param avvisi avvisi del trimestre, normalizzati e ordinati
     */
    void completa(ArrayNode segnali, ArrayNode avvisi) {
        radice.set("segnali", segnali);
        radice.set("avvisi", avvisi);
    }

    /** {@return i passi in ordine di esecuzione} */
    ArrayNode passi() {
        return (ArrayNode) radice.get("passi");
    }

    /** {@return i segnali SSE consegnati, ordinati} */
    ArrayNode segnali() {
        return (ArrayNode) radice.get("segnali");
    }

    /** {@return gli avvisi del trimestre registrati, ordinati} */
    ArrayNode avvisi() {
        return (ArrayNode) radice.get("avvisi");
    }

    /**
     * @param nome nome del passo
     * @return il passo con quel nome
     * @throws AssertionError se lo scenario non l'ha eseguito
     */
    JsonNode passo(String nome) {
        for (JsonNode passo : passi()) {
            if (nome.equals(passo.get("passo").stringValue())) {
                return passo;
            }
        }
        throw new AssertionError("Passo non eseguito: " + nome);
    }

    /** {@return i nomi dei passi in ordine} */
    List<String> nomiPassi() {
        List<String> nomi = new ArrayList<>();
        passi().forEach(passo -> nomi.add(passo.get("passo").stringValue()));
        return nomi;
    }

    /**
     * Scrive il risultato in JSON leggibile, creando la cartella se manca.
     *
     * @param file destinazione
     */
    void scrivi(Path file) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, testo(radice));
        } catch (IOException errore) {
            throw new UncheckedIOException("Risultato della parità non scritto in " + file, errore);
        }
    }

    /**
     * @param nodo parte di un risultato
     * @return il nodo in JSON indentato
     */
    static String testo(JsonNode nodo) {
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(nodo);
    }
}
