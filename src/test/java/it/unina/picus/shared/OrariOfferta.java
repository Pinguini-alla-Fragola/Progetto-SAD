package it.unina.picus.shared;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import tools.jackson.databind.json.JsonMapper;

/** Dati della #652 riutilizzati nella trattativa della #656. Il lunedì include una pausa. */
public final class OrariOfferta {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Intervalli volutamente fuori ordine per verificare la lettura cronologica. */
    public static final String SETTIMANA = """
            [{"giorno":3,"inizio":"09:15","fine":"11:30"},
             {"giorno":1,"inizio":"14:00","fine":"16:00"},
             {"giorno":1,"inizio":"09:00","fine":"11:00"}]
            """;

    private OrariOfferta() {}

    /** Corpo per la dichiarazione di una misura con fasce valide. */
    public static String singola(boolean esterna) {
        return """
                {"tramiteProfessionista":%s,"fasce":%s}
                """.formatted(esterna, SETTIMANA);
    }

    /** Corpo multiplo con una sola dichiarazione di orari per ciascuna misura, anche se ripetuta. */
    public static String multipla(boolean esterna, long... misure) {
        var orari = Arrays.stream(misure).distinct().boxed()
                .collect(Collectors.toMap(Object::toString, id -> JSON.readTree(SETTIMANA)));
        return JSON.writeValueAsString(Map.of("misure", misure, "tramiteProfessionista", esterna, "fascePerMisura", orari));
    }
}
