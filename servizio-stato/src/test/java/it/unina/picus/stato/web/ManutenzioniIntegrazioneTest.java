package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.ERRORE;
import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.BEARER;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.PERCORSO;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.TOKEN;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.adesso;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.corpo;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.corpoTesto;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.json;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.manutenzioneIn;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.manutenzioni;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.percorsoAggiornamenti;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.statoComponente;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * #309 · Test di integrazione delle manutenzioni nel servizio di stato avviato per intero (#307, #393): controller
 * di gestione, filtro del token, registro, archivio su file, sonde di disponibilità, aggregazione del riepilogo e
 * storico giornaliero lavorano insieme. Ogni prova avvia le proprie istanze su archivi in una cartella temporanea e
 * con servizi monitorati simulati; quando serve un ciclo di rilevazione con una manutenzione già in corso, la
 * manutenzione si pubblica su un'istanza, la si ferma e se ne avvia una nuova sullo stesso archivio: il primo ciclo
 * parte all'avvio e nessuna prova attende il minuto della rilevazione periodica. Che il fermo durante una
 * manutenzione non apra un disservizio si vede solo dopo tre cicli: lo verifica StatoDaRegistroManutenzioneTest.
 */
@Tag("task-309")
@Tag("US-297")
@DisplayName("#309 · Integrazione delle manutenzioni con archivio, sonde, riepilogo e storico")
class ManutenzioniIntegrazioneTest {
    @TempDir
    Path cartella;

    private ComponenteFinto picusOperativo;
    private ComponenteFinto picusFermo;
    private ComponenteFinto rendicontazioneOperativa;
    private ComponenteFinto rendicontazioneFerma;
    private ComponenteFinto oscuratore;

    @BeforeEach
    void avviaComponenti() {
        picusOperativo = ComponenteFinto.avvia(OPERATIVO);
        picusFermo = ComponenteFinto.avvia(ERRORE);
        rendicontazioneOperativa = ComponenteFinto.avvia(OPERATIVO);
        rendicontazioneFerma = ComponenteFinto.avvia(ERRORE);
        oscuratore = ComponenteFinto.avvia(OPERATIVO);
    }

    @AfterEach
    void fermaComponenti() {
        for (var componente : List.of(picusOperativo, picusFermo, rendicontazioneOperativa, rendicontazioneFerma,
            oscuratore)) {
            componente.close();
        }
    }

    private Path archivio() {
        return cartella.resolve("manutenzioni").resolve("manutenzioni.json");
    }

    private ServizioManutenzioniUs297 avvia(String storico, ComponenteFinto picus, ComponenteFinto rendicontazione) {
        return ServizioManutenzioniUs297.avvia(cartella.resolve(storico), archivio(), TOKEN, picus, rendicontazione,
            oscuratore);
    }

    @Test
    @DisplayName("Le manutenzioni pubblicate restano nel file e ricompaiono identiche dopo il riavvio del servizio")
    void persistenzaDopoRiavvio() throws IOException {
        Instant ora = adesso();
        Map<String, Object> futura;
        Map<String, Object> conclusa;
        try (var primo = avvia("storico-1", picusOperativo, rendicontazioneOperativa)) {
            futura = primo.pubblica("Futura US-297 sintetico", "Motivo futuro", List.of("picus"),
                ora.plus(Duration.ofDays(1)), ora.plus(Duration.ofDays(1)).plus(Duration.ofHours(2)));
            var aggiornata = primo.post(percorsoAggiornamenti((String) futura.get("id")), BEARER,
                corpoTesto("Confermata sintetica"));
            assertThat(aggiornata.statusCode()).isEqualTo(200);
            futura = json(aggiornata);
            var daChiudere = primo.pubblica("Conclusa US-297 sintetico", "Motivo concluso", List.of("oscuratore"),
                ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(1)));
            conclusa = primo.chiudi((String) daChiudere.get("id"), "Chiusa sintetica");
        }

        assertThat(Files.readString(archivio(), StandardCharsets.UTF_8)).as("il file contiene entrambe")
            .contains((String) futura.get("id"), (String) conclusa.get("id"));
        try (var secondo = avvia("storico-2", picusOperativo, rendicontazioneOperativa)) {
            var stato = secondo.stato();

            assertThat(stato.get("manutenzioniDisponibili")).isEqualTo(true);
            assertThat(manutenzioneIn(stato, (String) futura.get("id"))).as("programmata, con l'aggiornamento")
                .contains(futura);
            assertThat(manutenzioneIn(stato, (String) conclusa.get("id"))).as("nello storico").contains(conclusa);
        }
    }

    @Test
    @DisplayName("Con il servizio essenziale fermo per una manutenzione in corso il riepilogo è manutenzione, non interruzione")
    void fermoPrevistoNonEInterruzione() {
        try (var servizio = avvia("storico", picusFermo, rendicontazioneOperativa)) {
            var primaDellIntervento = servizio.attendi("picus rilevato non disponibile",
                s -> s.get("ultimaRilevazione") != null && "NON_DISPONIBILE".equals(statoComponente(s, "picus")));
            assertThat(primaDellIntervento.get("riepilogo")).isEqualTo("INTERRUZIONE");
            Instant ora = adesso();

            String id = (String) servizio.pubblica("Fermo previsto US-297 sintetico", "Aggiornamento sintetico",
                List.of("picus"), ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(1))).get("id");

            var durante = servizio.stato();
            assertThat(statoComponente(durante, "picus")).as("la sonda lo vede fermo, ma è in manutenzione")
                .isEqualTo("IN_MANUTENZIONE");
            assertThat(durante.get("riepilogo")).as("subito, senza attendere la rilevazione successiva")
                .isEqualTo("MANUTENZIONE");

            servizio.chiudi(id, null);

            var dopo = servizio.stato();
            assertThat(statoComponente(dopo, "picus")).as("dopo la chiusura torna lo stato rilevato")
                .isEqualTo("NON_DISPONIBILE");
            assertThat(dopo.get("riepilogo")).isEqualTo("INTERRUZIONE");
        }
    }

    @Test
    @DisplayName("La riapertura richiede il token e il monitoraggio informativo sopravvive al riavvio")
    void ripristinoPersistente() throws IOException {
        var ora = adesso();
        String id;
        Map<String, Object> ripristinata;
        try (var primo = avvia("prima-riapertura", picusOperativo, rendicontazioneOperativa)) {
            var manutenzione = primo.pubblica("Rilascio sintetico", "Aggiornamento", List.of("picus"),
                    ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofMinutes(45)));
            assertThat(manutenzione).doesNotContainKey("ripristinataIl");
            assertThat(Files.readString(archivio(), StandardCharsets.UTF_8)).doesNotContain("ripristinataIl");
            id = (String) manutenzione.get("id");
            String percorso = PERCORSO + "/" + id + "/ripristino";
            assertThat(primo.post(percorso, null, null).statusCode()).isEqualTo(401);
            var risposta = primo.post(percorso, BEARER, null);
            assertThat(risposta.statusCode()).isEqualTo(200);
            ripristinata = json(risposta);
            var riapertura = ServizioStatoAvviato.istante(ripristinata, "ripristinataIl");
            assertThat(ServizioStatoAvviato.istante(ripristinata, "fine"))
                    .isEqualTo(riapertura.plus(Duration.ofMinutes(5)));
        }
        try (var secondo = avvia("dopo-riapertura", picusFermo, rendicontazioneOperativa)) {
            var stato = secondo.attendiPrimaRilevazione();
            assertThat(manutenzioneIn(stato, id)).contains(ripristinata);
            assertThat(statoComponente(stato, "picus")).isEqualTo("NON_DISPONIBILE");
            assertThat(stato.get("riepilogo")).isEqualTo("INTERRUZIONE");
        }
    }

    @Test
    @DisplayName("Il guasto di un servizio non interessato dalla manutenzione continua a contare nel riepilogo")
    void guastoNonInteressatoConta() {
        try (var servizio = avvia("storico", picusOperativo, rendicontazioneFerma)) {
            servizio.attendi("rendicontazione rilevata non disponibile",
                s -> s.get("ultimaRilevazione") != null
                    && "NON_DISPONIBILE".equals(statoComponente(s, "rendicontazione")));
            Instant ora = adesso();

            String id = (String) servizio.pubblica("Solo PICUS US-297 sintetico", "Motivo", List.of("picus"),
                ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(1))).get("id");

            var stato = servizio.stato();
            assertThat(statoComponente(stato, "picus")).isEqualTo("IN_MANUTENZIONE");
            assertThat(statoComponente(stato, "rendicontazione")).isEqualTo("NON_DISPONIBILE");
            assertThat(stato.get("riepilogo")).as("il guasto è peggio della manutenzione").isEqualTo("GUASTO_PARZIALE");
            servizio.chiudi(id, null);
        }
    }

    @Test
    @DisplayName("Nello storico dei 90 giorni il giorno del fermo durante la manutenzione risulta in manutenzione")
    void storicoGiornaliero() {
        Instant ora = adesso();
        String id;
        try (var preparazione = avvia("storico-preparazione", picusOperativo, rendicontazioneOperativa)) {
            id = (String) preparazione.pubblica("Fermo nello storico US-297 sintetico", "Motivo", List.of("picus"),
                ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(2))).get("id");
        }

        try (var servizio = avvia("storico-giornaliero", picusFermo, rendicontazioneOperativa)) {
            var stato = servizio.attendiPrimaRilevazione();

            var picus = ServizioStatoAvviato.componente(stato, "picus");
            String giorno = ServizioStatoAvviato.istante(picus, "rilevatoIl").atZone(ServizioManutenzioniUs297.ROMA)
                .toLocalDate().toString();
            assertThat(picus.get("stato")).isEqualTo("IN_MANUTENZIONE");
            assertThat(giorni(picus)).as("campione del giorno italiano della rilevazione")
                .containsEntry(giorno, "IN_MANUTENZIONE");
            assertThat(manutenzioneIn(stato, id).orElseThrow().get("stato")).isEqualTo("IN_CORSO");
            servizio.chiudi(id, null);
        }
    }

    @Test
    @DisplayName("Archivio illeggibile: il servizio resta attivo, scritture 503, file intatto; corretto il file riprende da solo")
    void archivioIlleggibile() throws IOException {
        Files.createDirectories(archivio().getParent());
        byte[] rotto = "[{\"id\": tronc".getBytes(StandardCharsets.UTF_8);
        Files.write(archivio(), rotto);

        try (var servizio = avvia("storico", picusOperativo, rendicontazioneOperativa)) {
            var stato = servizio.attendiPrimaRilevazione();
            assertThat(stato.get("manutenzioniDisponibili")).as("sconosciute, non assenti").isEqualTo(false);
            assertThat(manutenzioni(stato)).isEmpty();
            assertThat(statoComponente(stato, "picus")).as("pagina e rilevazioni continuano").isEqualTo("OPERATIVO");
            Instant inizio = adesso().plus(Duration.ofDays(1));
            String richiesta = corpo("Durante il guasto US-297 sintetico", "Motivo", List.of("picus"), inizio,
                inizio.plus(Duration.ofHours(1)));

            var rifiutata = servizio.post(PERCORSO, BEARER, richiesta);

            assertThat(rifiutata.statusCode()).as(rifiutata.body()).isEqualTo(503);
            assertThat(json(rifiutata)).containsOnlyKeys("errore");
            assertThat(Files.readAllBytes(archivio())).as("il file originale non viene toccato").isEqualTo(rotto);

            Files.writeString(archivio(), "[]", StandardCharsets.UTF_8);
            var accettata = servizio.post(PERCORSO, BEARER, richiesta);

            assertThat(accettata.statusCode()).as("dopo il ripristino: " + accettata.body()).isEqualTo(201);
            var ripristinato = servizio.stato();
            assertThat(ripristinato.get("manutenzioniDisponibili")).isEqualTo(true);
            assertThat(manutenzioneIn(ripristinato, (String) json(accettata).get("id"))).isPresent();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> giorni(Map<String, Object> componente) {
        return (Map<String, Object>) componente.get("giorni");
    }
}
