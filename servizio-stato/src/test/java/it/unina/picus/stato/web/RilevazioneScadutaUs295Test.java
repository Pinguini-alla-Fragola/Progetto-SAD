package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static it.unina.picus.stato.web.ServizioStatoAvviato.componente;
import static it.unina.picus.stato.web.ServizioStatoAvviato.componenti;
import static it.unina.picus.stato.web.ServizioStatoAvviato.id;
import static it.unina.picus.stato.web.ServizioStatoAvviato.istante;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * #295, CA-4 sulla risposta pubblica {@code /stato/stato.json}: rilevazione più vecchia della soglia e rilevazione
 * mai avvenuta. La soglia è quella pubblica {@code STATO_VALIDITA}, accorciata a pochi secondi; l'inizio del ciclo è
 * controllato da un PICUS simulato che trattiene la risposta, così la prova sa con certezza se una rilevazione è
 * conclusa o no. Valori limite: appena rilevata (valida) e oltre {@code validoFinoA} (scaduta).
 */
@Tag("US-295")
@DisplayName("#295 · Rilevazione scaduta o mancante in stato.json")
class RilevazioneScadutaUs295Test {
    private static final Duration SOGLIA = Duration.ofSeconds(3);
    private static final List<String> SERVIZI = List.of("picus", "rendicontazione", "oscuratore");

    @TempDir
    Path cartella;

    @Test
    @DisplayName("CA-04 · Rilevazione più vecchia della soglia: RILEVAZIONE_SCADUTA con l'orario dell'ultima rilevazione")
    void oltreLaSoglia() throws InterruptedException {
        try (var picus = ComponenteFinto.trattenuto();
             var rendicontazione = ComponenteFinto.avvia(OPERATIVO);
             var oscuratore = ComponenteFinto.avvia(OPERATIVO);
             var servizio = ServizioStatoAvviato.avvia(cartella, picus, rendicontazione, oscuratore,
                     Map.of("STATO_VALIDITA", SOGLIA.toString()))) {
            assertThat(picus.attendiRichiesta(ServizioStatoAvviato.ATTESA_MASSIMA)).as("ciclo di rilevazione avviato")
                    .isTrue();
            Instant rilascio = Instant.now();
            picus.rilascia();

            var fresca = servizio.attendiPrimaRilevazione();
            Instant ultima = istante(fresca, "ultimaRilevazione");
            Instant validoFinoA = istante(fresca, "validoFinoA");
            assertThat(fresca.get("riepilogo")).as("entro la soglia la rilevazione vale").isEqualTo("OPERATIVO");
            assertThat(ultima).as("ultimaRilevazione dopo il rilascio del ciclo").isAfterOrEqualTo(rilascio);
            assertThat(Duration.between(ultima, validoFinoA)).as("validoFinoA = ultimaRilevazione + STATO_VALIDITA")
                    .isEqualTo(SOGLIA);

            var scaduta = servizio.attendi("rilevazione scaduta",
                    stato -> "RILEVAZIONE_SCADUTA".equals(stato.get("riepilogo")));
            Instant letta = Instant.now();

            var soft = new SoftAssertions();
            soft.assertThat(letta).as("la scadenza non arriva prima di validoFinoA").isAfterOrEqualTo(validoFinoA);
            soft.assertThat(istante(scaduta, "ultimaRilevazione"))
                    .as("resta l'orario dell'ultima rilevazione disponibile").isEqualTo(ultima);
            soft.assertThat(istante(scaduta, "validoFinoA")).isEqualTo(validoFinoA);
            soft.assertThat(id(scaduta)).isEqualTo(SERVIZI);
            for (String id : SERVIZI) {
                soft.assertThat(componente(scaduta, id).get("stato")).as("nessuno stato vecchio spacciato per attuale: " + id)
                        .isEqualTo("SCONOSCIUTO");
                soft.assertThat(istante(componente(scaduta, id), "rilevatoIl")).as("rilevatoIl di " + id)
                        .isEqualTo(istante(componente(fresca, id), "rilevatoIl"));
            }
            soft.assertAll();
        }
    }

    @Test
    @DisplayName("CA-04 · Rilevazione mai avvenuta: RILEVAZIONE_SCADUTA senza orari inventati, poi la prima rilevazione")
    void maiAvvenuta() throws InterruptedException {
        try (var picus = ComponenteFinto.trattenuto();
             var rendicontazione = ComponenteFinto.avvia(OPERATIVO);
             var oscuratore = ComponenteFinto.avvia(OPERATIVO);
             var servizio = ServizioStatoAvviato.avvia(cartella, picus, rendicontazione, oscuratore)) {
            assertThat(picus.attendiRichiesta(ServizioStatoAvviato.ATTESA_MASSIMA)).as("ciclo di rilevazione avviato")
                    .isTrue();

            var senza = servizio.stato();
            picus.rilascia();

            var soft = new SoftAssertions();
            soft.assertThat(senza.get("riepilogo")).isEqualTo("RILEVAZIONE_SCADUTA");
            // Decisione 4 sulla #295: le chiavi ci sono e valgono null, non mancano.
            soft.assertThat(senza).as("chiavi presenti con valore null")
                    .containsEntry("ultimaRilevazione", null).containsEntry("validoFinoA", null);
            soft.assertThat(id(senza)).as("i servizi sono comunque elencati").isEqualTo(SERVIZI);
            for (var componente : componenti(senza)) {
                soft.assertThat(componente.get("stato")).as("stato di " + componente.get("id")).isEqualTo("SCONOSCIUTO");
                soft.assertThat(componente).as("rilevatoIl presente e null per " + componente.get("id"))
                        .containsEntry("rilevatoIl", null);
            }
            soft.assertAll();

            var dopo = servizio.attendiPrimaRilevazione();
            assertThat(dopo.get("riepilogo")).as("conclusa la prima rilevazione il riepilogo non è più scaduto")
                    .isNotEqualTo("RILEVAZIONE_SCADUTA");
            assertThat(componente(dopo, "rendicontazione").get("stato")).isEqualTo("OPERATIVO");
            assertThat(componente(dopo, "oscuratore").get("stato")).isEqualTo("OPERATIVO");
        }
    }
}
