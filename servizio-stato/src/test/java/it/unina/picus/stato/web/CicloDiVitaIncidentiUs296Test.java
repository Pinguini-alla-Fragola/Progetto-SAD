package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static it.unina.picus.stato.web.ServizioGestioneUs296.BEARER;
import static it.unina.picus.stato.web.ServizioGestioneUs296.PERCORSO;
import static it.unina.picus.stato.web.ServizioGestioneUs296.corpoTesto;
import static it.unina.picus.stato.web.ServizioGestioneUs296.json;
import static it.unina.picus.stato.web.ServizioGestioneUs296.percorsoAggiornamenti;
import static it.unina.picus.stato.web.ServizioGestioneUs296.percorsoRisoluzione;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.jayway.jsonpath.JsonPath;

/**
 * #296 / #306, CA-01 e CA-02 via HTTP: un membro del team apre un incidente, lo aggiorna e lo risolve con il token,
 * e un visitatore anonimo legge l'esito in {@code /stato/stato.json}. Transizioni di stato: in corso → in corso
 * (aggiornamento) → risolto (storico); dal risolto, e su un id inesistente, nessuna transizione è ammessa (409 e 404
 * di {@code docs/altro/pagina-stato-servizi.md}). Gli istanti assegnati dal servizio si verificano dentro l'intervallo
 * [prima, dopo] della richiesta; ogni confronto filtra l'incidente per id. Il confronto dei byte dell'archivio è
 * stato condiviso tra i metodi: la classe gira in un solo thread.
 */
@Tag("US-296")
@Execution(ExecutionMode.SAME_THREAD)
@DisplayName("#296 · Ciclo di vita degli incidenti: pubblicazione, aggiornamenti, risoluzione e storico")
class CicloDiVitaIncidentiUs296Test {
    /** Servizi monitorati dalla configurazione del modulo ({@code stato.componenti}). */
    private static final List<String> COINVOLTI = List.of("picus", "rendicontazione");

    @TempDir
    static Path cartella;

    private static ComponenteFinto picus;
    private static ComponenteFinto rendicontazione;
    private static ComponenteFinto oscuratore;
    private static ServizioGestioneUs296 servizio;

    @BeforeAll
    static void avvia() {
        picus = ComponenteFinto.avvia(OPERATIVO);
        rendicontazione = ComponenteFinto.avvia(OPERATIVO);
        oscuratore = ComponenteFinto.avvia(OPERATIVO);
        servizio = ServizioGestioneUs296.avvia(cartella.resolve("storico"),
                cartella.resolve("archivio-incidenti").resolve("incidenti.json"), ServizioGestioneUs296.TOKEN,
                picus, rendicontazione, oscuratore);
    }

    @AfterAll
    static void ferma() {
        for (AutoCloseable risorsa : new AutoCloseable[] {servizio, picus, rendicontazione, oscuratore}) {
            try {
                if (risorsa != null) risorsa.close();
            } catch (Exception e) {
                // Chiusura delle risorse di prova: nessun effetto sull'esito.
            }
        }
    }

    @Test
    @DisplayName("CA-01 · L'incidente pubblicato compare in stato.json con servizi coinvolti, ora di inizio e impatto")
    void pubblicazione() {
        Instant prima = Instant.now();
        var aperto = servizio.apri("Accesso lento US-296 sintetico", "RILEVANTE", COINVOLTI);
        Instant dopo = Instant.now();

        String id = (String) aperto.get("id");
        assertThat(id).as("id restituito per aggiornare e risolvere").isNotBlank();
        assertThat(aperto.get("titolo")).isEqualTo("Accesso lento US-296 sintetico");
        assertThat(aperto.get("impatto")).isEqualTo("RILEVANTE");
        assertThat(aperto.get("componenti")).as("servizi coinvolti").isEqualTo(COINVOLTI);
        assertThat(istante(aperto, "iniziatoIl")).as("ora di inizio assegnata alla pubblicazione")
                .isBetween(prima, dopo);
        assertThat(aperto.get("risoltoIl")).as("appena aperto è in corso").isNull();
        assertThat(aperto.get("aggiornamenti")).as("nessun aggiornamento all'apertura").isEqualTo(List.of());

        var stato = servizio.stato();
        assertThat(stato.get("incidentiDisponibili")).isEqualTo(true);
        var pubblico = servizio.incidentePubblico(id).orElseThrow(() -> new AssertionError(
                "Incidente " + id + " assente da stato.json: " + stato));
        assertThat(pubblico).as("stato.json mostra l'incidente nella stessa forma della risposta").isEqualTo(aperto);
        assertThat(inCorsoDelTeam()).as("l'incidente è tra quelli in corso").contains(id);
    }

    @Test
    @DisplayName("CA-02 · Gli aggiornamenti compaiono in stato.json in ordine, ciascuno con data e ora")
    void aggiornamenti() {
        String id = (String) servizio.apri("Rendicontazione ferma US-296 sintetico", "CRITICO",
                List.of("rendicontazione")).get("id");

        Instant prima1 = Instant.now();
        var dopoIlPrimo = aggiorna(id, "Primo aggiornamento sintetico");
        Instant dopo1 = Instant.now();
        Instant prima2 = Instant.now();
        var dopoIlSecondo = aggiorna(id, "Secondo aggiornamento sintetico");
        Instant dopo2 = Instant.now();

        assertThat(aggiornamentiDi(dopoIlPrimo)).hasSize(1);
        var pubblico = servizio.incidentePubblico(id).orElseThrow();
        assertThat(pubblico).as("stato.json coincide con l'ultima risposta").isEqualTo(dopoIlSecondo);
        var elenco = aggiornamentiDi(pubblico);
        assertThat(elenco).extracting(a -> a.get("testo")).as("testi, dal più vecchio al più recente")
                .containsExactly("Primo aggiornamento sintetico", "Secondo aggiornamento sintetico");
        assertThat(istante(elenco.get(0), "pubblicatoIl")).isBetween(prima1, dopo1);
        assertThat(istante(elenco.get(1), "pubblicatoIl")).isBetween(prima2, dopo2);
        assertThat(pubblico.get("risoltoIl")).as("gli aggiornamenti non chiudono l'incidente").isNull();
        assertThat(pubblico.get("impatto")).isEqualTo("CRITICO");
        assertThat(pubblico.get("componenti")).isEqualTo(List.of("rendicontazione"));
    }

    @Test
    @DisplayName("CA-02 · Dopo la risoluzione l'incidente passa nello storico con l'ora di chiusura e il messaggio finale")
    void risoluzioneConMessaggio() {
        var aperto = servizio.apri("Oscuramento rallentato US-296 sintetico", "MINORE", List.of("oscuratore"));
        String id = (String) aperto.get("id");
        aggiorna(id, "Causa individuata sintetica");
        assertThat(inCorsoDelTeam()).contains(id);

        Instant prima = Instant.now();
        var risposta = servizio.post(percorsoRisoluzione(id), BEARER, corpoTesto("Risolto in modo sintetico"));
        Instant dopo = Instant.now();

        assertThat(risposta.statusCode()).as("risoluzione: " + risposta.body()).isEqualTo(200);
        var risolto = json(risposta);
        var pubblico = servizio.incidentePubblico(id).orElseThrow(() -> new AssertionError(
                "Dopo la risoluzione l'incidente " + id + " deve restare in stato.json, nello storico"));
        assertThat(pubblico).isEqualTo(risolto);
        assertThat(istante(pubblico, "risoltoIl")).as("ora di chiusura").isBetween(prima, dopo)
                .isAfterOrEqualTo(istante(pubblico, "iniziatoIl"));
        assertThat(pubblico.get("iniziatoIl")).as("l'ora di inizio non cambia").isEqualTo(aperto.get("iniziatoIl"));
        var elenco = aggiornamentiDi(pubblico);
        assertThat(elenco).extracting(a -> a.get("testo")).as("il messaggio finale chiude la cronologia")
                .containsExactly("Causa individuata sintetica", "Risolto in modo sintetico");
        assertThat(istante(elenco.get(1), "pubblicatoIl")).isBetween(prima, dopo);
        assertThat(inCorsoDelTeam()).as("risolto, non è più tra quelli in corso").doesNotContain(id);
    }

    @Test
    @DisplayName("CA-02 · Risoluzione senza messaggio finale: ora di chiusura e cronologia invariata")
    void risoluzioneSenzaMessaggio() {
        String id = (String) servizio.apri("Accesso intermittente US-296 sintetico", "MINORE",
                List.of("picus")).get("id");
        var aggiornato = aggiorna(id, "Unico aggiornamento sintetico");

        Instant prima = Instant.now();
        var risposta = servizio.post(percorsoRisoluzione(id), BEARER, "{}");
        Instant dopo = Instant.now();

        assertThat(risposta.statusCode()).as("risoluzione senza testo: " + risposta.body()).isEqualTo(200);
        var pubblico = servizio.incidentePubblico(id).orElseThrow();
        assertThat(pubblico).isEqualTo(json(risposta));
        assertThat(istante(pubblico, "risoltoIl")).isBetween(prima, dopo);
        assertThat(pubblico.get("aggiornamenti")).as("nessun messaggio aggiunto")
                .isEqualTo(aggiornato.get("aggiornamenti"));
        assertThat(inCorsoDelTeam()).doesNotContain(id);
    }

    /** Stato di partenza dell'incidente nelle transizioni non ammesse. */
    enum Partenza { RISOLTO, INESISTENTE }

    /** Operazione tentata. */
    enum Operazione { AGGIORNAMENTO, RISOLUZIONE }

    static Stream<Arguments> transizioniNonAmmesse() {
        return Stream.of(
                Arguments.of(named("risolto → aggiornamento", Partenza.RISOLTO), Operazione.AGGIORNAMENTO, 409),
                Arguments.of(named("risolto → nuova risoluzione", Partenza.RISOLTO), Operazione.RISOLUZIONE, 409),
                Arguments.of(named("id inesistente → aggiornamento", Partenza.INESISTENTE), Operazione.AGGIORNAMENTO, 404),
                Arguments.of(named("id inesistente → risoluzione", Partenza.INESISTENTE), Operazione.RISOLUZIONE, 404));
    }

    @ParameterizedTest(name = "{0}: {2}")
    @MethodSource
    @DisplayName("CA-02 · Transizioni non ammesse: codice documentato, solo il messaggio d'errore e nulla cambia")
    void transizioniNonAmmesse(Partenza partenza, Operazione operazione, int codiceAtteso) {
        String titolo = "Chiuso US-296 sintetico " + UUID.randomUUID();
        String id;
        if (partenza == Partenza.RISOLTO) {
            id = (String) servizio.apri(titolo, "MINORE", List.of("picus")).get("id");
            assertThat(servizio.post(percorsoRisoluzione(id), BEARER, corpoTesto("Chiuso in modo sintetico"))
                    .statusCode()).isEqualTo(200);
        } else {
            id = "inesistente-us296-" + UUID.randomUUID();
        }
        var primaDelTentativo = servizio.incidentePubblico(id);
        byte[] archivioPrima = servizio.archivio();

        var percorso = operazione == Operazione.AGGIORNAMENTO ? percorsoAggiornamenti(id) : percorsoRisoluzione(id);
        var risposta = servizio.post(percorso, BEARER, corpoTesto("Tentativo sintetico non ammesso"));

        assertThat(risposta.statusCode()).as("codice: " + risposta.body()).isEqualTo(codiceAtteso);
        var corpo = json(risposta);
        assertThat(corpo).as("il corpo contiene solo il messaggio d'errore").containsOnlyKeys("errore");
        assertThat(corpo.get("errore")).asString().isNotBlank();
        assertThat(risposta.body()).as("nessun dato della risorsa nella risposta")
                .doesNotContain(id, titolo, "iniziatoIl", "risoltoIl", "aggiornamenti", "componenti");
        assertThat(servizio.incidentePubblico(id)).as("incidente pubblico invariato").isEqualTo(primaDelTentativo);
        assertThat(servizio.archivio()).as("incidenti.json invariato").isEqualTo(archivioPrima);
        if (partenza == Partenza.INESISTENTE) {
            assertThat(primaDelTentativo).as("nessun incidente creato con l'id inesistente").isEmpty();
        }
    }

    // Supporto

    private static Map<String, Object> aggiorna(String id, String testo) {
        var risposta = servizio.post(percorsoAggiornamenti(id), BEARER, corpoTesto(testo));
        assertThat(risposta.statusCode()).as("aggiornamento: " + risposta.body()).isEqualTo(200);
        return json(risposta);
    }

    /** Id degli incidenti in corso secondo {@code GET /gestione/incidenti}, letto con il token. */
    private static List<String> inCorsoDelTeam() {
        var risposta = servizio.get(PERCORSO, BEARER);
        assertThat(risposta.statusCode()).as("elenco in corso: " + risposta.body()).isEqualTo(200);
        return JsonPath.read(risposta.body(), "$[*].id");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> aggiornamentiDi(Map<String, Object> incidente) {
        return (List<Map<String, Object>>) incidente.get("aggiornamenti");
    }

    private static Instant istante(Map<String, Object> oggetto, String campo) {
        return ServizioStatoAvviato.istante(oggetto, campo);
    }
}
