package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.BEARER;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.PERCORSO;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.adesso;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.corpo;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.corpoGrezzo;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.corpoTesto;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.istante;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.italiano;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.json;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.manutenzioneIn;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.percorsoAggiornamenti;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.percorsoChiusura;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.percorsoManutenzione;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.statoComponente;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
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

/**
 * #297 / #309, CA-01 e CA-02 in black box: il servizio è usato solo dall'esterno, come da
 * docs/altro/pagina-stato-servizi.md. Un membro del team pubblica, modifica, aggiorna e chiude una manutenzione con il
 * token e un visitatore anonimo legge l'esito in /stato/stato.json: servizi interessati, motivo, inizio e fine con il
 * fuso orario, stato calcolato dalla finestra, «In manutenzione» sui componenti interessati e, dopo la chiusura,
 * l'intervento nello storico. Le classi di equivalenza e i valori limite vengono dalle regole documentate (tolleranza
 * di 5 minuti sull'inizio, durata massima di 7 giorni, date con offset, servizi monitorati).
 *
 * Le finestre usano istanti relativi all'ora reale con margini ampi: le prove non dipendono dal giorno in cui girano.
 * Ogni manutenzione in corso creata da una prova viene chiusa alla fine della prova stessa, così lo stato dei
 * componenti letto dalle altre non cambia; per questo la classe gira in un solo thread.
 */
@Tag("task-309")
@Tag("US-297")
@Tag("blackbox")
@Execution(ExecutionMode.SAME_THREAD)
@DisplayName("#297 · Manutenzioni programmate: pubblicazione, stato in corso e storico")
class ManutenzioniUs297BlackBoxTest {
    /**
     * Distanza dall'inizio o dalla fine previsti nelle prove dei passaggi automatici: lascia il tempo di pubblicare e
     * rileggere lo stato prima del passaggio anche su una CI lenta.
     */
    private static final Duration ATTESA_DEL_PASSAGGIO = Duration.ofSeconds(8);

    @TempDir
    static Path cartella;

    private static ComponenteFinto picus;
    private static ComponenteFinto rendicontazione;
    private static ComponenteFinto oscuratore;
    private static ServizioManutenzioniUs297 servizio;

    @BeforeAll
    static void avvia() {
        picus = ComponenteFinto.avvia(OPERATIVO);
        rendicontazione = ComponenteFinto.avvia(OPERATIVO);
        oscuratore = ComponenteFinto.avvia(OPERATIVO);
        servizio = ServizioManutenzioniUs297.avvia(cartella.resolve("storico"),
            cartella.resolve("archivio-manutenzioni").resolve("manutenzioni.json"), ServizioManutenzioniUs297.TOKEN,
            picus, rendicontazione, oscuratore);
        servizio.attendiPrimaRilevazione();
    }

    @AfterAll
    static void ferma() {
        servizio.close();
        picus.close();
        rendicontazione.close();
        oscuratore.close();
    }

    // CA-01 · Pubblicazione e aggiornamento

    @Test
    @DisplayName("CA-01 · La manutenzione pubblicata compare con servizi, motivo, inizio e fine e fuso Europe/Rome")
    void pubblicazione() {
        Instant inizio = adesso().plus(Duration.ofDays(1));
        Instant fine = inizio.plus(Duration.ofMinutes(90));

        var pubblicata = servizio.pubblica("Aggiornamento database US-297 sintetico", "Nuova versione sintetica",
            List.of("picus", "rendicontazione"), inizio, fine);

        String id = (String) pubblicata.get("id");
        assertThat(id).as("id restituito per modificare, aggiornare e chiudere").isNotBlank();
        assertThat(pubblicata.get("titolo")).isEqualTo("Aggiornamento database US-297 sintetico");
        assertThat(pubblicata.get("motivo")).isEqualTo("Nuova versione sintetica");
        assertThat(pubblicata.get("componenti")).as("servizi interessati").isEqualTo(List.of("picus", "rendicontazione"));
        assertThat(istante(pubblicata, "inizio")).as("inizio previsto").isEqualTo(inizio);
        assertThat(istante(pubblicata, "fine")).as("fine prevista").isEqualTo(fine);
        assertThat(pubblicata.get("fusoOrario")).as("fuso orario della finestra").isEqualTo("Europe/Rome");
        assertThat(pubblicata.get("stato")).as("prima dell'inizio").isEqualTo("PROGRAMMATA");
        assertThat(pubblicata.get("aggiornamenti")).isEqualTo(List.of());

        var stato = servizio.stato();
        assertThat(stato.get("manutenzioniDisponibili")).isEqualTo(true);
        assertThat(manutenzioneIn(stato, id)).as("stato.json mostra la manutenzione come la risposta")
            .contains(pubblicata);
        assertThat(statoComponente(stato, "picus")).as("una manutenzione futura non cambia lo stato del servizio")
            .isEqualTo("OPERATIVO");
    }

    @Test
    @DisplayName("CA-01 · Una data con offset Z e la stessa con offset +01:00 indicano lo stesso istante")
    void offsetEquivalenti() {
        Instant inizio = adesso().plus(Duration.ofDays(2));
        Instant fine = inizio.plus(Duration.ofHours(1));

        var risposta = servizio.post(PERCORSO, BEARER, corpoGrezzo("Offset Z US-297 sintetico", "Prova offset",
            List.of("oscuratore"), "\"" + inizio + "\"", "\"" + italiano(fine) + "\""));

        assertThat(risposta.statusCode()).as(risposta.body()).isEqualTo(201);
        var pubblicata = json(risposta);
        assertThat(istante(pubblicata, "inizio")).isEqualTo(inizio);
        assertThat(istante(pubblicata, "fine")).isEqualTo(fine);
    }

    @Test
    @DisplayName("CA-01 · Prima dell'inizio la modifica cambia tutti i dati e la pagina mostra quelli nuovi")
    void modificaPrimaDellInizio() {
        Instant inizio = adesso().plus(Duration.ofDays(1));
        String id = (String) servizio.pubblica("Da modificare US-297 sintetico", "Motivo iniziale", List.of("picus"),
            inizio, inizio.plus(Duration.ofHours(1))).get("id");
        Instant nuovoInizio = inizio.plus(Duration.ofDays(1));
        Instant nuovaFine = nuovoInizio.plus(Duration.ofHours(3));

        var risposta = servizio.put(percorsoManutenzione(id), BEARER, corpo("Modificata US-297 sintetico",
            "Motivo aggiornato", List.of("oscuratore", "rendicontazione"), nuovoInizio, nuovaFine));

        assertThat(risposta.statusCode()).as("modifica: " + risposta.body()).isEqualTo(200);
        var modificata = json(risposta);
        assertThat(modificata.get("id")).isEqualTo(id);
        assertThat(modificata.get("titolo")).isEqualTo("Modificata US-297 sintetico");
        assertThat(modificata.get("motivo")).isEqualTo("Motivo aggiornato");
        assertThat(modificata.get("componenti")).isEqualTo(List.of("oscuratore", "rendicontazione"));
        assertThat(istante(modificata, "inizio")).isEqualTo(nuovoInizio);
        assertThat(istante(modificata, "fine")).isEqualTo(nuovaFine);
        assertThat(modificata.get("fusoOrario")).isEqualTo("Europe/Rome");
        assertThat(servizio.manutenzionePubblica(id)).contains(modificata);
    }

    @Test
    @DisplayName("CA-01 · Gli aggiornamenti compaiono in ordine, ciascuno con data e ora")
    void aggiornamenti() {
        Instant inizio = adesso().plus(Duration.ofDays(1));
        String id = (String) servizio.pubblica("Con aggiornamenti US-297 sintetico", "Motivo", List.of("picus"),
            inizio, inizio.plus(Duration.ofHours(1))).get("id");

        Instant prima1 = Instant.now();
        var r1 = servizio.post(percorsoAggiornamenti(id), BEARER, corpoTesto("Confermata sintetica"));
        Instant dopo1 = Instant.now();
        var r2 = servizio.post(percorsoAggiornamenti(id), BEARER, corpoTesto("Durata stimata sintetica"));

        assertThat(r1.statusCode()).as(r1.body()).isEqualTo(200);
        assertThat(r2.statusCode()).as(r2.body()).isEqualTo(200);
        var pubblica = servizio.manutenzionePubblica(id).orElseThrow();
        assertThat(pubblica).isEqualTo(json(r2));
        var elenco = aggiornamentiDi(pubblica);
        assertThat(elenco).extracting(a -> a.get("testo"))
            .containsExactly("Confermata sintetica", "Durata stimata sintetica");
        assertThat(istante(elenco.get(0), "pubblicatoIl")).isBetween(prima1, dopo1);
        assertThat(pubblica.get("stato")).as("gli aggiornamenti non cambiano lo stato").isEqualTo("PROGRAMMATA");
    }

    /** Pubblicazioni da rifiutare: ogni corpo è costruito sull'ora dell'esecuzione e su un titolo unico. */
    static Stream<Arguments> pubblicazioniNonValide() {
        return Stream.of(
            caso("inizio 6 minuti nel passato (oltre la tolleranza di 5)", t -> corpo(t.titolo(), "M",
                List.of("picus"), t.ora().minus(Duration.ofMinutes(6)), t.ora().plus(Duration.ofHours(1)))),
            caso("durata di 7 giorni e 1 minuto", t -> corpo(t.titolo(), "M", List.of("picus"),
                t.ora().plus(Duration.ofHours(1)), t.ora().plus(Duration.ofHours(1)).plus(Duration.ofDays(7))
                    .plus(Duration.ofMinutes(1)))),
            caso("fine uguale all'inizio", t -> corpo(t.titolo(), "M", List.of("picus"),
                t.ora().plus(Duration.ofHours(1)), t.ora().plus(Duration.ofHours(1)))),
            caso("fine prima dell'inizio", t -> corpo(t.titolo(), "M", List.of("picus"),
                t.ora().plus(Duration.ofHours(2)), t.ora().plus(Duration.ofHours(1)))),
            caso("data senza offset", t -> corpoGrezzo(t.titolo(), "M", List.of("picus"),
                "\"2030-12-07T21:00:00\"", "\"2030-12-07T22:00:00\"")),
            caso("data come numero", t -> corpoGrezzo(t.titolo(), "M", List.of("picus"),
                String.valueOf(t.ora().plus(Duration.ofHours(1)).getEpochSecond()),
                String.valueOf(t.ora().plus(Duration.ofHours(2)).getEpochSecond()))),
            caso("inizio mancante", t -> corpoGrezzo(t.titolo(), "M", List.of("picus"), "null",
                "\"" + italiano(t.ora().plus(Duration.ofHours(2))) + "\"")),
            caso("servizio non monitorato", t -> corpo(t.titolo(), "M", List.of("picus", "inesistente"),
                t.ora().plus(Duration.ofHours(1)), t.ora().plus(Duration.ofHours(2)))),
            caso("nessun servizio", t -> corpo(t.titolo(), "M", List.of(),
                t.ora().plus(Duration.ofHours(1)), t.ora().plus(Duration.ofHours(2)))),
            caso("motivo vuoto", t -> corpo(t.titolo(), " ", List.of("picus"),
                t.ora().plus(Duration.ofHours(1)), t.ora().plus(Duration.ofHours(2)))),
            caso("motivo di 501 caratteri", t -> corpo(t.titolo(), "m".repeat(501), List.of("picus"),
                t.ora().plus(Duration.ofHours(1)), t.ora().plus(Duration.ofHours(2)))));
    }

    /** Ora dell'esecuzione e titolo unico del tentativo. */
    record Tentativo(Instant ora, String titolo) {}

    private static Arguments caso(String nome, Function<Tentativo, String> corpo) {
        return Arguments.of(named(nome, corpo));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pubblicazioniNonValide")
    @DisplayName("CA-01 · Pubblicazione non valida: 400 con il solo messaggio d'errore e nulla pubblicato")
    void pubblicazioneNonValida(Function<Tentativo, String> corpo) {
        var tentativo = new Tentativo(adesso(), "Non valida US-297 " + UUID.randomUUID());
        byte[] archivioPrima = servizio.archivio();

        var risposta = servizio.post(PERCORSO, BEARER, corpo.apply(tentativo));

        assertThat(risposta.statusCode()).as("codice: " + risposta.body()).isEqualTo(400);
        assertThat(json(risposta)).as("solo il messaggio d'errore").containsOnlyKeys("errore");
        assertThat(servizio.manutenzioniConTitolo(tentativo.titolo())).as("nessuna manutenzione pubblicata").isEmpty();
        assertThat(servizio.archivio()).as("manutenzioni.json invariato").isEqualTo(archivioPrima);
    }

    @Test
    @DisplayName("CA-01 · Valori limite accettati: inizio 4 minuti nel passato e durata di esattamente 7 giorni")
    void valoriLimiteAccettati() {
        Instant ora = adesso();
        var giaIniziata = servizio.pubblica("Appena partita US-297 sintetico", "Limite tolleranza", List.of("oscuratore"),
            ora.minus(Duration.ofMinutes(4)), ora.plus(Duration.ofHours(1)));
        try {
            Instant inizio = ora.plus(Duration.ofDays(1));
            var settimana = servizio.pubblica("Una settimana US-297 sintetico", "Limite durata", List.of("oscuratore"),
                inizio, inizio.plus(Duration.ofDays(7)));

            assertThat(giaIniziata.get("stato")).as("entro la tolleranza è già in corso").isEqualTo("IN_CORSO");
            assertThat(Duration.between(istante(settimana, "inizio"), istante(settimana, "fine")))
                .isEqualTo(Duration.ofDays(7));
        } finally {
            servizio.chiudi((String) giaIniziata.get("id"), null);
        }
    }

    // CA-02 · In manutenzione durante l'intervento, poi nello storico

    @Test
    @DisplayName("CA-02 · Durante l'intervento i componenti interessati risultano «In manutenzione», gli altri no")
    void inManutenzione() {
        Instant ora = adesso();
        var inCorso = servizio.pubblica("In corso US-297 sintetico", "Intervento sintetico",
            List.of("picus", "oscuratore"), ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(2)));
        String id = (String) inCorso.get("id");
        try {
            var stato = servizio.stato();

            assertThat(inCorso.get("stato")).isEqualTo("IN_CORSO");
            assertThat(manutenzioneIn(stato, id).orElseThrow().get("stato")).isEqualTo("IN_CORSO");
            assertThat(statoComponente(stato, "picus")).isEqualTo("IN_MANUTENZIONE");
            assertThat(statoComponente(stato, "oscuratore")).isEqualTo("IN_MANUTENZIONE");
            assertThat(statoComponente(stato, "rendicontazione")).as("servizio non interessato").isEqualTo("OPERATIVO");
            assertThat(stato.get("riepilogo")).as("nessun guasto: il riepilogo dice manutenzione")
                .isEqualTo("MANUTENZIONE");
        } finally {
            servizio.chiudi(id, null);
        }
    }

    @Test
    @DisplayName("CA-02 · Dopo la chiusura l'intervento è nello storico con l'ora di fine e i servizi tornano operativi")
    void chiusuraNelloStorico() {
        Instant ora = adesso();
        var inCorso = servizio.pubblica("Da chiudere US-297 sintetico", "Intervento sintetico", List.of("picus"),
            ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(2)));
        String id = (String) inCorso.get("id");
        assertThat(statoComponente(servizio.stato(), "picus")).isEqualTo("IN_MANUTENZIONE");

        Instant prima = Instant.now();
        var risposta = servizio.post(percorsoChiusura(id), BEARER, corpoTesto("Intervento completato sintetico"));
        Instant dopo = Instant.now();

        assertThat(risposta.statusCode()).as("chiusura: " + risposta.body()).isEqualTo(200);
        var chiusa = json(risposta);
        var stato = servizio.stato();
        var nelloStorico = manutenzioneIn(stato, id).orElseThrow(() -> new AssertionError(
            "Dopo la chiusura la manutenzione " + id + " deve restare in stato.json, nello storico"));
        assertThat(nelloStorico).isEqualTo(chiusa);
        assertThat(nelloStorico.get("stato")).isEqualTo("CONCLUSA");
        assertThat(istante(nelloStorico, "fine")).as("la fine diventa l'ora della chiusura").isBetween(prima, dopo);
        assertThat(nelloStorico.get("inizio")).as("l'inizio non cambia").isEqualTo(inCorso.get("inizio"));
        assertThat(aggiornamentiDi(nelloStorico)).extracting(a -> a.get("testo"))
            .containsExactly("Intervento completato sintetico");
        assertThat(statoComponente(stato, "picus")).isEqualTo("OPERATIVO");
        assertThat(stato.get("riepilogo")).isEqualTo("OPERATIVO");
    }

    @Test
    @DisplayName("CA-02 · Chiudere una manutenzione non iniziata la annulla: conclusa subito, senza durata, nello storico")
    void annullamento() {
        Instant inizio = adesso().plus(Duration.ofDays(1));
        String id = (String) servizio.pubblica("Da annullare US-297 sintetico", "Rinviata", List.of("picus"), inizio,
            inizio.plus(Duration.ofHours(1))).get("id");

        var chiusa = servizio.chiudi(id, null);

        assertThat(chiusa.get("stato")).isEqualTo("CONCLUSA");
        assertThat(chiusa.get("inizio")).as("senza durata").isEqualTo(chiusa.get("fine"));
        assertThat(istante(chiusa, "fine")).isBefore(inizio);
        assertThat(chiusa.get("aggiornamenti")).as("senza messaggio finale").isEqualTo(List.of());
        assertThat(servizio.manutenzionePubblica(id)).contains(chiusa);
    }

    @Test
    @DisplayName("CA-02 · La manutenzione inizia all'ora prevista senza che nessuno scriva")
    void iniziaDaSola() {
        Instant inizio = adesso().plus(ATTESA_DEL_PASSAGGIO);
        String id = (String) servizio.pubblica("Parte da sola US-297 sintetico", "Intervento sintetico",
            List.of("rendicontazione"), inizio, inizio.plus(Duration.ofHours(1))).get("id");
        try {
            assertThat(servizio.manutenzionePubblica(id).orElseThrow().get("stato")).isEqualTo("PROGRAMMATA");

            var stato = servizio.attendi("manutenzione in corso all'ora di inizio",
                s -> manutenzioneIn(s, id).map(m -> "IN_CORSO".equals(m.get("stato"))).orElse(false));

            assertThat(Instant.now()).isAfterOrEqualTo(inizio);
            assertThat(statoComponente(stato, "rendicontazione")).isEqualTo("IN_MANUTENZIONE");
        } finally {
            servizio.chiudi(id, null);
        }
    }

    @Test
    @DisplayName("CA-02 · La manutenzione finisce all'ora prevista e passa nello storico senza che nessuno scriva")
    void finisceDaSola() {
        Instant ora = adesso();
        Instant fine = ora.plus(ATTESA_DEL_PASSAGGIO);
        String id = (String) servizio.pubblica("Finisce da sola US-297 sintetico", "Intervento breve sintetico",
            List.of("rendicontazione"), ora.minus(Duration.ofMinutes(1)), fine).get("id");
        assertThat(statoComponente(servizio.stato(), "rendicontazione")).isEqualTo("IN_MANUTENZIONE");

        var stato = servizio.attendi("manutenzione conclusa all'ora di fine",
            s -> manutenzioneIn(s, id).map(m -> "CONCLUSA".equals(m.get("stato"))).orElse(false));

        assertThat(Instant.now()).isAfterOrEqualTo(fine);
        assertThat(istante(manutenzioneIn(stato, id).orElseThrow(), "fine")).as("la fine resta quella prevista")
            .isEqualTo(fine);
        assertThat(statoComponente(stato, "rendicontazione")).isEqualTo("OPERATIVO");
    }

    /** Operazioni tentate su una manutenzione già conclusa. */
    enum Operazione { MODIFICA, AGGIORNAMENTO, CHIUSURA }

    static Stream<Operazione> operazioniSulloStorico() {
        return Stream.of(Operazione.values());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operazioniSulloStorico")
    @DisplayName("CA-02 · Lo storico resta fisso: su una manutenzione conclusa ogni operazione dà 409 e nulla cambia")
    void storicoFisso(Operazione operazione) {
        Instant inizio = adesso().plus(Duration.ofDays(1));
        String id = (String) servizio.pubblica("Conclusa US-297 " + operazione, "Motivo", List.of("picus"), inizio,
            inizio.plus(Duration.ofHours(1))).get("id");
        var conclusa = servizio.chiudi(id, "Chiusa sintetica");
        byte[] archivioPrima = servizio.archivio();

        var risposta = switch (operazione) {
            case MODIFICA -> servizio.put(percorsoManutenzione(id), BEARER, corpo("Riscritta", "Altro", List.of("picus"),
                inizio.plus(Duration.ofDays(1)), inizio.plus(Duration.ofDays(1)).plus(Duration.ofHours(1))));
            case AGGIORNAMENTO -> servizio.post(percorsoAggiornamenti(id), BEARER, corpoTesto("Tardivo sintetico"));
            case CHIUSURA -> servizio.post(percorsoChiusura(id), BEARER, corpoTesto("Di nuovo sintetico"));
        };

        assertThat(risposta.statusCode()).as("codice: " + risposta.body()).isEqualTo(409);
        assertThat(json(risposta)).containsOnlyKeys("errore");
        assertThat(servizio.manutenzionePubblica(id)).as("manutenzione nello storico invariata").contains(conclusa);
        assertThat(servizio.archivio()).as("manutenzioni.json invariato").isEqualTo(archivioPrima);
    }

    @Test
    @DisplayName("CA-02 · Durante l'intervento si allunga solo la fine; cambiare altro dà 409 e nulla cambia")
    void modificaDurante() {
        Instant ora = adesso();
        var inCorso = servizio.pubblica("Da allungare US-297 sintetico", "Motivo", List.of("oscuratore"),
            ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(1)));
        String id = (String) inCorso.get("id");
        Instant inizio = istante(inCorso, "inizio");
        try {
            Instant nuovaFine = ora.plus(Duration.ofHours(2));
            var allungata = servizio.put(percorsoManutenzione(id), BEARER, corpo("Da allungare US-297 sintetico",
                "Motivo", List.of("oscuratore"), inizio, nuovaFine));
            assertThat(allungata.statusCode()).as(allungata.body()).isEqualTo(200);
            assertThat(istante(json(allungata), "fine")).isEqualTo(nuovaFine);
            var dopoAllungamento = servizio.manutenzionePubblica(id).orElseThrow();

            var altroTitolo = servizio.put(percorsoManutenzione(id), BEARER, corpo("Titolo cambiato", "Motivo",
                List.of("oscuratore"), inizio, nuovaFine));

            assertThat(altroTitolo.statusCode()).as(altroTitolo.body()).isEqualTo(409);
            assertThat(servizio.manutenzionePubblica(id)).contains(dopoAllungamento);
        } finally {
            servizio.chiudi(id, null);
        }
    }

    @Test
    @DisplayName("CA-02 · Operazioni su una manutenzione inesistente: 404 e nessuna manutenzione creata")
    void inesistente() {
        String id = "man-inesistente-us297-" + UUID.randomUUID();
        byte[] archivioPrima = servizio.archivio();

        var aggiornamento = servizio.post(percorsoAggiornamenti(id), BEARER, corpoTesto("Testo sintetico"));
        var chiusura = servizio.post(percorsoChiusura(id), BEARER, null);

        assertThat(aggiornamento.statusCode()).isEqualTo(404);
        assertThat(chiusura.statusCode()).isEqualTo(404);
        assertThat(servizio.manutenzionePubblica(id)).isEmpty();
        assertThat(servizio.archivio()).isEqualTo(archivioPrima);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> aggiornamentiDi(Map<String, Object> manutenzione) {
        return (List<Map<String, Object>>) manutenzione.get("aggiornamenti");
    }
}
