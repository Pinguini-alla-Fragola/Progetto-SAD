package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Richiesta del browser da inoltrare al servizio. Il corpo si legge una volta sola, mentre viene inviato.
 *
 * @param metodo metodo HTTP
 * @param percorso percorso dell'API, da {@code /api/monitoraggio}, già codificato come nella richiesta
 * @param query parte dopo il punto interrogativo, già codificata; {@code null} se non c'è
 * @param intestazioni intestazioni da inviare, per nome
 * @param corpo corpo della richiesta; {@code null} se non c'è
 * @param lunghezza byte del corpo, o {@code -1} se non si conoscono in anticipo
 */
public record RichiestaInoltrata(String metodo, String percorso, String query, Map<String, List<String>> intestazioni,
        InputStream corpo, long lunghezza) {

    public RichiestaInoltrata {
        Objects.requireNonNull(metodo, "metodo");
        Objects.requireNonNull(percorso, "percorso");
        intestazioni = Map.copyOf(intestazioni);
    }
}
