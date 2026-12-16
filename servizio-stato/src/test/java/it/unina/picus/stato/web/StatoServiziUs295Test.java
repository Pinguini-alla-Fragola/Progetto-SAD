package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.ERRORE;
import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.LENTO;
import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.SPENTO;
import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.TROPPE_RICHIESTE;
import static it.unina.picus.stato.web.ServizioStatoAvviato.componente;
import static it.unina.picus.stato.web.ServizioStatoAvviato.componenti;
import static it.unina.picus.stato.web.ServizioStatoAvviato.id;
import static it.unina.picus.stato.web.ServizioStatoAvviato.istante;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.stato.web.ComponenteFinto.Comportamento;

/**
 * #295, CA-1, CA-2 e CA-3 sulla risposta pubblica {@code /stato/stato.json}. Tabella di decisione: per ogni
 * combinazione di comportamenti dei tre servizi simulati (PICUS, Rendicontazione, oscuratore RizzoPII) si attende uno
 * stato del riepilogo e uno stato per ciascun componente. Le regole attese sono quelle di
 * {@code docs/altro/pagina-stato-servizi.md}: 2xx operativo, 429 o risposta di almeno due secondi degradato, altro codice o
 * connessione rifiutata non disponibile; guasto di PICUS (essenziale) interruzione, guasto di un servizio accessorio
 * guasto parziale. Ogni caso avvia un'istanza propria del servizio e legge il primo ciclo di rilevazione.
 */
@Tag("US-295")
@DisplayName("#295 · Stato di PICUS, Rendicontazione e RizzoPII in stato.json")
class StatoServiziUs295Test {
    private static final List<String> SERVIZI = List.of("picus", "rendicontazione", "oscuratore");
    private static final Duration VALIDITA_PREDEFINITA = Duration.ofMinutes(5);
    /** Decisione sulla #295 (CapHello, 13:38), applicata dalla #469: nome pubblico dell'id stabile oscuratore. */
    private static final String NOME_OSCURAMENTO = "Oscuramento dati personali";

    @TempDir
    Path cartella;

    @Test
    @DisplayName("CA-01 · Con rilevazioni disponibili ogni servizio ha il suo stato e l'ora della rilevazione")
    void tuttiOperativi() {
        try (var picus = ComponenteFinto.avvia(OPERATIVO);
             var rendicontazione = ComponenteFinto.avvia(OPERATIVO);
             var oscuratore = ComponenteFinto.avvia(OPERATIVO)) {
            Instant inizio = Instant.now();
            try (var servizio = ServizioStatoAvviato.avvia(cartella, picus, rendicontazione, oscuratore)) {
                var stato = servizio.attendiPrimaRilevazione();
                Instant fine = Instant.now();

                assertThat(id(stato)).as("servizi pubblicati, nell'ordine della configurazione").isEqualTo(SERVIZI);
                assertThat(componente(stato, "picus").get("nome")).isEqualTo("PICUS");
                assertThat(componente(stato, "rendicontazione").get("nome")).isEqualTo("Rendicontazione");
                assertThat(componente(stato, "oscuratore").get("nome")).as("nome pubblicato per RizzoPII")
                        .asString().isNotBlank();
                verifica(stato, "OPERATIVO", Map.of("picus", "OPERATIVO", "rendicontazione", "OPERATIVO",
                        "oscuratore", "OPERATIVO"), inizio, fine);
                assertThat(Duration.between(istante(stato, "ultimaRilevazione"), istante(stato, "validoFinoA")))
                        .as("validoFinoA = ultimaRilevazione + STATO_VALIDITA predefinita (PT5M)")
                        .isEqualTo(VALIDITA_PREDEFINITA);
                assertThat(List.of(picus.richieste(), rendicontazione.richieste(), oscuratore.richieste()))
                        .as("ogni stato viene dall'interrogazione del proprio endpoint").allMatch(n -> n >= 1);
            }
        }
    }

    @Test
    @DisplayName("CA-01 · Nome pubblico «Oscuramento dati personali» con id stabile oscuratore")
    void nomePubblicoRizzoPii() {
        CorrezioniAttese.NOME_PUBBLICO_RIZZOPII.richiedi();
        try (var picus = ComponenteFinto.avvia(OPERATIVO);
             var rendicontazione = ComponenteFinto.avvia(OPERATIVO);
             var oscuratore = ComponenteFinto.avvia(OPERATIVO);
             var servizio = ServizioStatoAvviato.avvia(cartella, picus, rendicontazione, oscuratore)) {
            var stato = servizio.attendiPrimaRilevazione();

            var soft = new SoftAssertions();
            soft.assertThat(id(stato)).as("id stabili per API, storico e integrazioni").isEqualTo(SERVIZI);
            soft.assertThat(componente(stato, "picus").get("nome")).isEqualTo("PICUS");
            soft.assertThat(componente(stato, "rendicontazione").get("nome")).isEqualTo("Rendicontazione");
            soft.assertThat(componente(stato, "oscuratore").get("nome")).as("nome pubblico dell'id oscuratore")
                    .isEqualTo(NOME_OSCURAMENTO);
            soft.assertAll();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guastiIsolati")
    @DisplayName("CA-02 · Guasto isolato di Rendicontazione o RizzoPII: guasto parziale, gli altri restano verificati")
    void guastoIsolato(Comportamento picus, Comportamento rendicontazione, Comportamento oscuratore,
                       String riepilogo) {
        var stato = verificaCaso(picus, rendicontazione, oscuratore, riepilogo);

        var coinvolti = componenti(stato).stream().filter(c -> "NON_DISPONIBILE".equals(c.get("stato")))
                .map(c -> c.get("id")).toList();
        assertThat(coinvolti).as("la funzione coinvolta è una sola ed è quella guasta").containsExactly(
                rendicontazione == ERRORE || rendicontazione == SPENTO ? "rendicontazione" : "oscuratore");
        assertThat(componente(stato, "picus").get("stato")).as("PICUS resta verificato operativo")
                .isEqualTo("OPERATIVO");
    }

    static Stream<Arguments> guastiIsolati() {
        return Stream.of(
                caso("Rendicontazione risponde 503", OPERATIVO, ERRORE, OPERATIVO, "GUASTO_PARZIALE"),
                caso("Rendicontazione spenta (connessione rifiutata)", OPERATIVO, SPENTO, OPERATIVO, "GUASTO_PARZIALE"),
                caso("RizzoPII risponde 503", OPERATIVO, OPERATIVO, ERRORE, "GUASTO_PARZIALE"),
                caso("RizzoPII spento (connessione rifiutata)", OPERATIVO, OPERATIVO, SPENTO, "GUASTO_PARZIALE"),
                caso("Rendicontazione guasta e RizzoPII rallentato: il rallentamento resta visibile",
                        OPERATIVO, ERRORE, TROPPE_RICHIESTE, "GUASTO_PARZIALE"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("interruzioneEDegrado")
    @DisplayName("CA-03 · Indisponibilità di PICUS: interruzione generale, distinta dalla degradazione")
    void interruzioneEDegrado(Comportamento picus, Comportamento rendicontazione, Comportamento oscuratore,
                              String riepilogo) {
        verificaCaso(picus, rendicontazione, oscuratore, riepilogo);
    }

    static Stream<Arguments> interruzioneEDegrado() {
        return Stream.of(
                caso("PICUS risponde 503", ERRORE, OPERATIVO, OPERATIVO, "INTERRUZIONE"),
                caso("PICUS spento (connessione rifiutata)", SPENTO, OPERATIVO, OPERATIVO, "INTERRUZIONE"),
                caso("Tutti i servizi spenti", SPENTO, SPENTO, SPENTO, "INTERRUZIONE"),
                caso("PICUS spento e RizzoPII rallentato: prevale l'interruzione", SPENTO, OPERATIVO, TROPPE_RICHIESTE,
                        "INTERRUZIONE"),
                caso("PICUS risponde 429: degradazione, non interruzione", TROPPE_RICHIESTE, OPERATIVO, OPERATIVO,
                        "DEGRADATO"),
                caso("PICUS risponde dopo 2,5 s: degradazione, non interruzione", LENTO, OPERATIVO, OPERATIVO,
                        "DEGRADATO"),
                caso("Rendicontazione risponde 429: degradazione, non guasto parziale", OPERATIVO, TROPPE_RICHIESTE,
                        OPERATIVO, "DEGRADATO"));
    }

    private static Arguments caso(String nome, Comportamento picus, Comportamento rendicontazione,
                                  Comportamento oscuratore, String riepilogo) {
        return Arguments.of(named(nome, picus), rendicontazione, oscuratore, riepilogo);
    }

    /** Avvia i tre servizi simulati e il servizio di stato, poi verifica il primo ciclo di rilevazione. */
    private Map<String, Object> verificaCaso(Comportamento picus, Comportamento rendicontazione,
                                             Comportamento oscuratore, String riepilogo) {
        try (var finto1 = ComponenteFinto.avvia(picus);
             var finto2 = ComponenteFinto.avvia(rendicontazione);
             var finto3 = ComponenteFinto.avvia(oscuratore)) {
            Instant inizio = Instant.now();
            try (var servizio = ServizioStatoAvviato.avvia(cartella, finto1, finto2, finto3)) {
                var stato = servizio.attendiPrimaRilevazione();
                var attesi = new LinkedHashMap<String, String>();
                attesi.put("picus", atteso(picus));
                attesi.put("rendicontazione", atteso(rendicontazione));
                attesi.put("oscuratore", atteso(oscuratore));
                verifica(stato, riepilogo, attesi, inizio, Instant.now());
                for (var finto : List.of(finto1, finto2, finto3)) {
                    if (finto.comportamento() != SPENTO) {
                        assertThat(finto.richieste()).as("endpoint simulato interrogato").isPositive();
                    }
                }
                return stato;
            }
        }
    }

    /** Stato pubblico atteso per un comportamento, secondo le regole documentate della sonda. */
    private static String atteso(Comportamento comportamento) {
        return switch (comportamento) {
            case OPERATIVO -> "OPERATIVO";
            case LENTO, TROPPE_RICHIESTE -> "DEGRADATO";
            case ERRORE, SPENTO -> "NON_DISPONIBILE";
        };
    }

    /**
     * Riepilogo, stato di ogni servizio per id e orari: {@code ultimaRilevazione} cade dentro la prova e ogni
     * {@code rilevatoIl} appartiene allo stesso ciclo, cioè non è successivo alla sua chiusura.
     */
    private static void verifica(Map<String, Object> stato, String riepilogo, Map<String, String> attesi,
                                 Instant inizio, Instant fine) {
        Instant ultima = istante(stato, "ultimaRilevazione");
        var soft = new SoftAssertions();
        soft.assertThat(stato.get("riepilogo")).as("riepilogo").isEqualTo(riepilogo);
        soft.assertThat(id(stato)).as("servizi pubblicati").isEqualTo(SERVIZI);
        attesi.forEach((id, atteso) -> soft.assertThat(componente(stato, id).get("stato"))
                .as("stato di " + id).isEqualTo(atteso));
        soft.assertThat(ultima).as("ultimaRilevazione dentro la prova").isBetween(inizio, fine);
        soft.assertThat(istante(stato, "validoFinoA")).as("validoFinoA successivo all'ultima rilevazione")
                .isAfter(ultima);
        for (String id : SERVIZI) {
            soft.assertThat(istante(componente(stato, id), "rilevatoIl")).as("rilevatoIl di " + id)
                    .isBetween(inizio, ultima);
        }
        soft.assertAll();
    }
}
