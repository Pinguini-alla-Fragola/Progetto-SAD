package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.BEARER;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.PERCORSO;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.TOKEN;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.adesso;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.corpo;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.corpoTesto;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.istante;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.percorsoAggiornamenti;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.percorsoChiusura;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.percorsoManutenzione;
import static it.unina.picus.stato.web.ServizioManutenzioniUs297.statoComponente;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
 * #297 / #309, CA-03 in black box: chi non ha i permessi di gestione non pubblica, non aggiorna e non chiude
 * manutenzioni, anche chiamando l'API direttamente. Matrice operazione (pubblicazione, modifica, aggiornamento,
 * chiusura) per credenziale (intestazione assente, token errato della stessa lunghezza, schema diverso da Bearer,
 * «Bearer» senza valore, gestione disattivata). Per ogni cella: 401 come da docs/pagina-stato-servizi.md, nessun corpo
 * né dato della risorsa nella risposta, nessun reindirizzamento, manutenzione pubblica (filtrata per id) e byte di
 * manutenzioni.json identici prima e dopo, nessuna manutenzione creata con il titolo tentato. Subito dopo la stessa
 * richiesta con il token del team deve riuscire: così un 401 dovuto a una richiesta malformata della prova non passa
 * per un diniego.
 *
 * Il bersaglio di ogni cella è una manutenzione in corso, così si verifica anche che lo stato «In manutenzione» del
 * servizio interessato non cambi dopo il tentativo. Due istanze: una con il token configurato e una con la gestione
 * disattivata (STATO_GESTIONE_TOKEN vuoto); il bersaglio dell'istanza disattivata è stato pubblicato prima con il
 * token da un'istanza sullo stesso archivio, poi fermata. Gli archivi sono condivisi tra i metodi: la classe gira in
 * un solo thread.
 */
@Tag("task-309")
@Tag("US-297")
@Tag("blackbox")
@Execution(ExecutionMode.SAME_THREAD)
@DisplayName("#297 · Pubblicazione, aggiornamento e chiusura delle manutenzioni negate senza permessi")
class DinieghiManutenzioniUs297BlackBoxTest {
    /** Stessa lunghezza del token del team, valore diverso. */
    private static final String TOKEN_ERRATO = new StringBuilder(TOKEN).reverse().toString();

    @TempDir
    static Path cartella;

    private static ComponenteFinto picus;
    private static ComponenteFinto rendicontazione;
    private static ComponenteFinto oscuratore;
    private static ServizioManutenzioniUs297 attiva;
    private static ServizioManutenzioniUs297 disattiva;
    private static Map<String, Object> bersaglioDisattiva;

    @BeforeAll
    static void avvia() {
        picus = ComponenteFinto.avvia(OPERATIVO);
        rendicontazione = ComponenteFinto.avvia(OPERATIVO);
        oscuratore = ComponenteFinto.avvia(OPERATIVO);
        attiva = ServizioManutenzioniUs297.avvia(cartella.resolve("attiva-storico"),
            cartella.resolve("attiva-manutenzioni").resolve("manutenzioni.json"), TOKEN, picus, rendicontazione,
            oscuratore);
        attiva.attendiPrimaRilevazione();

        Path archivioDisattiva = cartella.resolve("disattiva-manutenzioni").resolve("manutenzioni.json");
        try (var preparazione = ServizioManutenzioniUs297.avvia(cartella.resolve("preparazione-storico"),
            archivioDisattiva, TOKEN, picus, rendicontazione, oscuratore)) {
            Instant ora = adesso();
            bersaglioDisattiva = preparazione.pubblica("Bersaglio gestione disattivata US-297 sintetico", "Motivo",
                List.of("oscuratore"), ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(6)));
        }
        disattiva = ServizioManutenzioniUs297.avvia(cartella.resolve("disattiva-storico"), archivioDisattiva, "",
            picus, rendicontazione, oscuratore);
        disattiva.attendiPrimaRilevazione();
    }

    @AfterAll
    static void ferma() {
        for (AutoCloseable risorsa : new AutoCloseable[] {attiva, disattiva, picus, rendicontazione, oscuratore}) {
            try {
                if (risorsa != null) risorsa.close();
            } catch (Exception e) {
                // Chiusura delle risorse di prova: nessun effetto sull'esito.
            }
        }
    }

    /** Operazioni di gestione: percorso, metodo ed esito con il token del team. */
    enum Operazione {
        PUBBLICAZIONE(201), MODIFICA(200), AGGIORNAMENTO(200), CHIUSURA(200);

        final int codiceConToken;

        Operazione(int codiceConToken) {
            this.codiceConToken = codiceConToken;
        }

        /** Esegue l'operazione sul bersaglio con l'intestazione indicata; il testo rende riconoscibile il tentativo. */
        HttpResponse<String> esegui(ServizioManutenzioniUs297 servizio, Map<String, Object> bersaglio,
                                    String autorizzazione, String testo) {
            String id = (String) bersaglio.get("id");
            return switch (this) {
                case PUBBLICAZIONE -> {
                    Instant inizio = adesso().plus(Duration.ofDays(1));
                    yield servizio.post(PERCORSO, autorizzazione, corpo(testo, "Motivo tentato",
                        List.of("picus", "rendicontazione"), inizio, inizio.plus(Duration.ofHours(1))));
                }
                // Durante l'intervento la modifica ammessa è l'allungamento della fine, con gli altri campi invariati.
                case MODIFICA -> servizio.put(percorsoManutenzione(id), autorizzazione, corpo(
                    (String) bersaglio.get("titolo"), (String) bersaglio.get("motivo"), componenti(bersaglio),
                    istante(bersaglio, "inizio"), istante(bersaglio, "fine").plus(Duration.ofHours(1))));
                case AGGIORNAMENTO -> servizio.post(percorsoAggiornamenti(id), autorizzazione, corpoTesto(testo));
                case CHIUSURA -> servizio.post(percorsoChiusura(id), autorizzazione, corpoTesto(testo));
            };
        }
    }

    /** Credenziale presentata, con l'istanza a cui si rivolge. */
    enum Credenziale {
        INTESTAZIONE_ASSENTE(null, false),
        TOKEN_ERRATO_STESSA_LUNGHEZZA("Bearer " + TOKEN_ERRATO, false),
        SCHEMA_DIVERSO_DA_BEARER("Basic " + TOKEN, false),
        BEARER_SENZA_VALORE("Bearer", false),
        GESTIONE_DISATTIVATA(BEARER, true);

        final String intestazione;
        final boolean suIstanzaDisattivata;

        Credenziale(String intestazione, boolean suIstanzaDisattivata) {
            this.intestazione = intestazione;
            this.suIstanzaDisattivata = suIstanzaDisattivata;
        }
    }

    static Stream<Arguments> matrice() {
        return Arrays.stream(Operazione.values()).flatMap(operazione -> Arrays.stream(Credenziale.values())
            .map(credenziale -> Arguments.of(operazione, credenziale)));
    }

    @Test
    @DisplayName("CA-03 · Precondizioni: token errato di pari lunghezza e bersaglio della gestione disattivata pubblicato")
    void precondizioni() {
        assertThat(TOKEN).as("token di prova di almeno 32 caratteri").hasSizeGreaterThanOrEqualTo(32);
        assertThat(TOKEN_ERRATO).hasSameSizeAs(TOKEN).isNotEqualTo(TOKEN);
        var stato = disattiva.stato();
        assertThat(ServizioManutenzioniUs297.manutenzioneIn(stato, (String) bersaglioDisattiva.get("id")))
            .as("la manutenzione pubblicata con il token resta dopo il riavvio con la gestione disattivata")
            .contains(bersaglioDisattiva);
        assertThat(statoComponente(stato, "oscuratore")).isEqualTo("IN_MANUTENZIONE");
    }

    @ParameterizedTest(name = "{0} con {1}")
    @MethodSource("matrice")
    @DisplayName("CA-03 · Richiesta diretta all'API senza permessi: 401 e informazioni pubblicate invariate")
    void diniego(Operazione operazione, Credenziale credenziale) {
        var servizio = credenziale.suIstanzaDisattivata ? disattiva : attiva;
        var bersaglio = credenziale.suIstanzaDisattivata ? bersaglioDisattiva : bersaglioInCorso(operazione, credenziale);
        String id = (String) bersaglio.get("id");
        String testoTentato = "Tentativo " + operazione + " " + credenziale + " US-297 sintetico";
        var statoPrima = servizio.stato();
        var manutenzionePrima = ServizioManutenzioniUs297.manutenzioneIn(statoPrima, id)
            .orElseThrow(() -> new AssertionError("Bersaglio " + id + " assente da stato.json"));
        String servizioInteressato = componenti(bersaglio).getFirst();
        assertThat(statoComponente(statoPrima, servizioInteressato)).isEqualTo("IN_MANUTENZIONE");
        byte[] archivioPrima = servizio.archivio();
        assertThat(archivioPrima).as("manutenzioni.json già scritto").isNotEmpty();

        var risposta = operazione.esegui(servizio, bersaglio, credenziale.intestazione, testoTentato);

        assertThat(risposta.statusCode()).as("operazione negata: " + risposta.body()).isEqualTo(401);
        assertThat(risposta.body()).as("diniego senza corpo: nessun dato della risorsa né il token").isEmpty();
        assertThat(risposta.headers().firstValue("Location")).as("diniego senza reindirizzamento").isEmpty();
        var statoDopo = servizio.stato();
        assertThat(ServizioManutenzioniUs297.manutenzioneIn(statoDopo, id)).as("manutenzione pubblica invariata")
            .contains(manutenzionePrima);
        assertThat(statoComponente(statoDopo, servizioInteressato)).as("il servizio resta in manutenzione")
            .isEqualTo("IN_MANUTENZIONE");
        assertThat(servizio.manutenzioniConTitolo(testoTentato)).as("nessuna manutenzione creata").isEmpty();
        assertThat(servizio.archivio()).as("manutenzioni.json invariato").isEqualTo(archivioPrima);

        controlloPositivo(operazione, credenziale, bersaglio, testoTentato);
    }

    /**
     * Bersaglio dell'istanza attiva: una manutenzione in corso su un servizio dedicato alla cella, pubblicata con il
     * token. Ogni cella ne crea una propria, perché il controllo positivo può chiuderla.
     */
    private static Map<String, Object> bersaglioInCorso(Operazione operazione, Credenziale credenziale) {
        Instant ora = adesso();
        return attiva.pubblica("Bersaglio " + operazione + " " + credenziale + " US-297 sintetico", "Motivo bersaglio",
            List.of("rendicontazione"), ora.minus(Duration.ofMinutes(1)), ora.plus(Duration.ofHours(2)));
    }

    /**
     * La stessa operazione, con lo stesso testo, ripetuta con il token del team sull'istanza attiva riesce e produce
     * l'effetto atteso. Per la gestione disattivata l'intestazione è proprio quella del tentativo negato; il bersaglio
     * è allora una manutenzione dell'istanza attiva. Alla fine nessuna manutenzione in corso resta aperta.
     */
    private static void controlloPositivo(Operazione operazione, Credenziale credenziale, Map<String, Object> bersaglio,
                                          String testo) {
        var suAttiva = credenziale.suIstanzaDisattivata ? bersaglioInCorso(operazione, credenziale) : bersaglio;
        String id = (String) suAttiva.get("id");
        byte[] archivioPrima = attiva.archivio();

        var risposta = operazione.esegui(attiva, suAttiva, BEARER, testo);

        assertThat(risposta.statusCode()).as("controllo positivo con il token: " + risposta.body())
            .isEqualTo(operazione.codiceConToken);
        assertThat(attiva.archivio()).as("con il token l'archivio cambia").isNotEqualTo(archivioPrima);
        switch (operazione) {
            case PUBBLICAZIONE -> assertThat(attiva.manutenzioniConTitolo(testo)).as("manutenzione pubblicata").hasSize(1);
            case MODIFICA -> assertThat(istante(attiva.manutenzionePubblica(id).orElseThrow(), "fine"))
                .as("fine allungata").isEqualTo(istante(suAttiva, "fine").plus(Duration.ofHours(1)));
            case AGGIORNAMENTO -> assertThat(attiva.manutenzionePubblica(id).orElseThrow().get("aggiornamenti"))
                .asString().contains(testo);
            case CHIUSURA -> assertThat(attiva.manutenzionePubblica(id).orElseThrow().get("stato"))
                .as("manutenzione chiusa").isEqualTo("CONCLUSA");
        }
        if (operazione != Operazione.CHIUSURA) attiva.chiudi(id, null);
    }

    @SuppressWarnings("unchecked")
    private static List<String> componenti(Map<String, Object> manutenzione) {
        return (List<String>) manutenzione.get("componenti");
    }
}
