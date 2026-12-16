package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static it.unina.picus.stato.web.ServizioGestioneUs296.BEARER;
import static it.unina.picus.stato.web.ServizioGestioneUs296.PERCORSO;
import static it.unina.picus.stato.web.ServizioGestioneUs296.TOKEN;
import static it.unina.picus.stato.web.ServizioGestioneUs296.corpoApertura;
import static it.unina.picus.stato.web.ServizioGestioneUs296.corpoTesto;
import static it.unina.picus.stato.web.ServizioGestioneUs296.percorsoAggiornamenti;
import static it.unina.picus.stato.web.ServizioGestioneUs296.percorsoRisoluzione;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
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
 * #296 / #306, CA-03: chi non ha i permessi di gestione non pubblica né modifica incidenti, anche chiamando l'API
 * direttamente. Matrice operazione (apertura, aggiornamento, risoluzione) × credenziale (intestazione assente, token
 * errato della stessa lunghezza, schema diverso da Bearer, «Bearer» senza valore, gestione disattivata). Per ogni
 * cella: 401 come da {@code docs/altro/pagina-stato-servizi.md}, corpo vuoto e nessuna intestazione {@code Location}
 * (convenzione del team per i dinieghi non autenticati), nessun dato della risorsa nella risposta, incidente
 * pubblico (filtrato per id) e byte di {@code incidenti.json} identici prima e dopo, nessun incidente creato con il
 * titolo tentato. Subito dopo la stessa richiesta con il token del team deve riuscire: così un 401 causato da una
 * richiesta malformata della prova non passa per un diniego.
 *
 * <p>Due istanze: una con il token configurato e una con la gestione disattivata ({@code STATO_GESTIONE_TOKEN}
 * vuoto). L'incidente bersaglio dell'istanza disattivata è stato pubblicato prima con il token da un'istanza sullo
 * stesso archivio, poi fermata. Gli archivi sono stato condiviso tra i metodi: la classe gira in un solo thread.
 */
@Tag("US-296")
@Execution(ExecutionMode.SAME_THREAD)
@DisplayName("#296 · Pubblicazione e modifica degli incidenti negate senza permessi di gestione")
class DinieghiGestioneIncidentiUs296Test {
    /** Stessa lunghezza del token del team, valore diverso. */
    private static final String TOKEN_ERRATO = new StringBuilder(TOKEN).reverse().toString();

    @TempDir
    static Path cartella;

    private static ComponenteFinto picus;
    private static ComponenteFinto rendicontazione;
    private static ComponenteFinto oscuratore;
    private static ServizioGestioneUs296 attiva;
    private static ServizioGestioneUs296 disattiva;
    private static String bersaglioDisattiva;
    private static Map<String, Object> bersaglioDisattivaPubblicato;

    @BeforeAll
    static void avvia() {
        picus = ComponenteFinto.avvia(OPERATIVO);
        rendicontazione = ComponenteFinto.avvia(OPERATIVO);
        oscuratore = ComponenteFinto.avvia(OPERATIVO);
        attiva = ServizioGestioneUs296.avvia(cartella.resolve("attiva-storico"),
                cartella.resolve("attiva-incidenti").resolve("incidenti.json"), TOKEN, picus, rendicontazione,
                oscuratore);

        Path archivioDisattiva = cartella.resolve("disattiva-incidenti").resolve("incidenti.json");
        try (var preparazione = ServizioGestioneUs296.avvia(cartella.resolve("preparazione-storico"),
                archivioDisattiva, TOKEN, picus, rendicontazione, oscuratore)) {
            bersaglioDisattivaPubblicato = preparazione.apri("Bersaglio gestione disattivata US-296 sintetico",
                    "RILEVANTE", List.of("picus"));
            bersaglioDisattiva = (String) bersaglioDisattivaPubblicato.get("id");
        }
        disattiva = ServizioGestioneUs296.avvia(cartella.resolve("disattiva-storico"), archivioDisattiva, "",
                picus, rendicontazione, oscuratore);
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

    /** Operazioni di gestione: percorso, corpo documentato ed esito con il token del team. */
    enum Operazione {
        APERTURA(201), AGGIORNAMENTO(200), RISOLUZIONE(200);

        final int codiceConToken;

        Operazione(int codiceConToken) {
            this.codiceConToken = codiceConToken;
        }

        String percorso(String id) {
            return switch (this) {
                case APERTURA -> PERCORSO;
                case AGGIORNAMENTO -> percorsoAggiornamenti(id);
                case RISOLUZIONE -> percorsoRisoluzione(id);
            };
        }

        String corpo(String testo) {
            return this == APERTURA ? corpoApertura(testo, "CRITICO", List.of("picus", "oscuratore")) : corpoTesto(testo);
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
        assertThat(disattiva.incidentePubblico(bersaglioDisattiva))
                .as("l'incidente aperto con il token resta pubblico dopo il riavvio con la gestione disattivata")
                .contains(bersaglioDisattivaPubblicato);
    }

    @ParameterizedTest(name = "{0} con {1}")
    @MethodSource("matrice")
    @DisplayName("CA-03 · Richiesta diretta all'API senza permessi: 401 e dati pubblicati invariati")
    void diniego(Operazione operazione, Credenziale credenziale) {
        var servizio = credenziale.suIstanzaDisattivata ? disattiva : attiva;
        String bersaglio = credenziale.suIstanzaDisattivata ? bersaglioDisattiva
                : (String) attiva.apri("Bersaglio " + operazione + " " + credenziale + " US-296 sintetico", "MINORE",
                        List.of("rendicontazione")).get("id");
        String testoTentato = "Tentativo " + operazione + " " + credenziale + " US-296 sintetico";
        var incidentePrima = servizio.incidentePubblico(bersaglio)
                .orElseThrow(() -> new AssertionError("Bersaglio " + bersaglio + " assente da stato.json"));
        byte[] archivioPrima = servizio.archivio();
        assertThat(archivioPrima).as("incidenti.json già scritto").isNotEmpty();

        var risposta = servizio.post(operazione.percorso(bersaglio), credenziale.intestazione,
                operazione.corpo(testoTentato));

        assertThat(risposta.statusCode()).as("operazione negata: " + risposta.body()).isEqualTo(401);
        assertThat(risposta.body()).as("la risposta non espone dati della risorsa né il token")
                .doesNotContain(bersaglio, (String) incidentePrima.get("titolo"), testoTentato, TOKEN,
                        "iniziatoIl", "aggiornamenti", "componenti");
        // Convenzione del team per i dinieghi non autenticati: nessun corpo e nessun reindirizzamento.
        // WWW-Authenticate non è fissato qui: il contratto non lo documenta.
        assertThat(risposta.body()).as("diniego senza corpo").isEmpty();
        assertThat(risposta.headers().firstValue("Location")).as("diniego senza intestazione Location").isEmpty();
        assertThat(servizio.incidentePubblico(bersaglio)).as("incidente pubblico invariato")
                .contains(incidentePrima);
        assertThat(servizio.incidentiConTitolo(testoTentato)).as("nessun incidente creato").isEmpty();
        assertThat(servizio.archivio()).as("incidenti.json invariato").isEqualTo(archivioPrima);

        controlloPositivo(operazione, credenziale, bersaglio, testoTentato);
    }

    /**
     * La stessa richiesta (stessa operazione, stesso corpo) con il token del team, sull'istanza con la gestione
     * attiva, riesce e produce l'effetto atteso. Per la gestione disattivata l'intestazione è proprio la stessa del
     * tentativo negato; il bersaglio è un incidente dell'istanza attiva.
     */
    private static void controlloPositivo(Operazione operazione, Credenziale credenziale, String bersaglio,
                                          String testo) {
        String id = credenziale.suIstanzaDisattivata
                ? (String) attiva.apri("Controllo positivo " + operazione + " US-296 sintetico", "MINORE",
                        List.of("picus")).get("id")
                : bersaglio;
        byte[] archivioPrima = attiva.archivio();

        var risposta = attiva.post(operazione.percorso(id), BEARER, operazione.corpo(testo));

        assertThat(risposta.statusCode()).as("controllo positivo con il token: " + risposta.body())
                .isEqualTo(operazione.codiceConToken);
        assertThat(attiva.archivio()).as("con il token l'archivio cambia").isNotEqualTo(archivioPrima);
        switch (operazione) {
            case APERTURA -> assertThat(attiva.incidentiConTitolo(testo)).as("incidente pubblicato").hasSize(1);
            case AGGIORNAMENTO -> assertThat(attiva.incidentePubblico(id).orElseThrow().get("aggiornamenti"))
                    .asString().contains(testo);
            case RISOLUZIONE -> assertThat(attiva.incidentePubblico(id).orElseThrow().get("risoltoIl"))
                    .as("incidente risolto").isNotNull();
        }
    }
}
