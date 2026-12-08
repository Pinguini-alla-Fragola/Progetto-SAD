package it.unina.picus.aggiornamenti.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.PostgresqlDiProva;

/**
 * Il flusso {@code GET /api/eventi} su Tomcat reale (#440, #439): intestazioni per i proxy, primo evento
 * {@code pronto}, segnale dopo il commit al Banco e non a un estraneo, battito, flusso sostituito oltre il limite,
 * chiusura all'uscita e alla revoca con riconnessione respinta. Il battito qui è di un secondo.
 */
@DisplayName("#440 Flusso degli aggiornamenti su Tomcat reale")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.session.cookie.secure=false",
        "picus.aggiornamenti.battito=PT1S"
})
@Import(PostgresqlDiProva.class)
@ExtendWith(OutputCaptureExtension.class)
class FlussoEventiTomcatTest {

    private static final String PASSWORD = "prova-" + UUID.randomUUID();
    private static final Duration ENTRO_TRE_SECONDI = Duration.ofSeconds(3);

    @LocalServerPort
    private int porta;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    private DatiSintetici dati;
    private long misuraId;
    private UUID banco;
    private UUID titolare;
    private UUID optEstranea;
    private final java.util.List<ClientSse.Flusso> aperti = new java.util.ArrayList<>();

    @BeforeEach
    void preparaAccount() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        misuraId = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        titolare = dati.opt("OPT titolare", "napoli");
        optEstranea = dati.opt("OPT estranea", "napoli");
        String hash = encoder.encode(PASSWORD);
        jdbc.update("update utenze_account set password_hash = ?", hash);
    }

    @AfterEach
    void chiudiFlussi() {
        aperti.forEach(ClientSse.Flusso::close);
    }

    @Test
    @DisplayName("Senza sessione il flusso risponde 401, senza redirect")
    void senzaSessione() throws Exception {
        var flusso = apri(new ClientSse(porta));

        assertThat(flusso.stato()).isEqualTo(401);
    }

    @Test
    @DisplayName("Il flusso esce subito, senza buffering né compressione, e comincia con pronto")
    void intestazioniEPronto() throws Exception {
        var flusso = apri(come(banco));

        assertThat(flusso.stato()).isEqualTo(200);
        assertThat(flusso.intestazione("Content-Type")).hasValueSatisfying(
                tipo -> assertThat(tipo).startsWith("text/event-stream"));
        assertThat(flusso.intestazione("X-Accel-Buffering")).hasValue("no");
        assertThat(flusso.intestazione("Content-Encoding")).isEmpty();
        assertThat(flusso.intestazione("Cache-Control")).hasValueSatisfying(
                valore -> assertThat(valore).contains("no-store"));
        var pronto = flusso.prossimo();
        assertThat(pronto.nome()).isEqualTo("pronto");
        assertThat(pronto.dati()).isEqualTo("{}");
        assertThat(pronto.riconnessione()).isEqualTo("2000");
        assertThat(flusso.prossimo().nome()).as("battito di un secondo").isEqualTo("battito");
    }

    @Test
    @DisplayName("Una richiesta inviata arriva al Banco entro 3 secondi con il solo id; un'altra OPT non la vede")
    void richiestaInviataAlBanco() throws Exception {
        var delBanco = apri(come(banco));
        var dellEstranea = apri(come(optEstranea));
        assertThat(delBanco.prossimo().nome()).isEqualTo("pronto");
        assertThat(dellEstranea.prossimo().nome()).isEqualTo("pronto");

        long inizio = System.nanoTime();
        var invio = come(titolare).post("/api/richieste", """
                {"misuraId": %d, "tipoDestinatario": "PERSONA", "comuneCodice": "napoli",
                 "description": "Descrizione di prova"}""".formatted(misuraId));
        assertThat(invio.statusCode()).isEqualTo(201);
        String id = JsonPath.read(invio.body(), "$.id");

        var segnale = delBanco.prossimo("richieste");
        assertThat(Duration.ofNanos(System.nanoTime() - inizio)).isLessThan(ENTRO_TRE_SECONDI);
        assertThat(segnale.dati()).isEqualTo("{\"id\":\"" + id + "\"}");
        assertThat(dellEstranea.nomiEntro(Duration.ofMillis(1500))).doesNotContain("richieste");
    }

    @Test
    @DisplayName("All'uscita il flusso si chiude senza errori della sicurezza e la riconnessione riceve 401")
    void uscita(CapturedOutput log) throws Exception {
        var utente = come(banco);
        var flusso = apri(utente);
        assertThat(flusso.prossimo().nome()).isEqualTo("pronto");

        assertThat(utente.post("/api/auth/logout", null).statusCode()).isEqualTo(204);

        assertThat(flusso.chiusoDalServer()).isTrue();
        assertThat(apri(utente).stato()).isEqualTo(401);
        // la chiusura passa da un dispatch ASYNC della richiesta già autorizzata, ora senza sessione
        assertThat(log.getAll()).doesNotContain("response is already committed");
    }

    @Test
    @DisplayName("Oltre il limite il più vecchio riceve sostituito, la sua riconnessione 204 e gli altri restano")
    void sostituitoOltreIlLimite() throws Exception {
        var utente = come(banco);
        var flussi = new java.util.ArrayList<ClientSse.Flusso>();
        for (int i = 0; i < 6; i++) {
            var flusso = apri(utente);
            assertThat(flusso.prossimo().nome()).isEqualTo("pronto");
            flussi.add(flusso);
        }

        var sostituito = flussi.getFirst().prossimo("sostituito");
        assertThat(sostituito).isNotNull();
        assertThat(sostituito.id()).isEqualTo("sostituito");
        assertThat(flussi.getFirst().chiusoDalServer()).isTrue();
        // EventSource si ricollega da solo rimandando l'ultimo id: il 204 lo ferma senza togliere posto agli altri
        assertThat(apri(utente, sostituito.id()).stato()).isEqualTo(204);
        for (var restante : flussi.subList(1, 6)) {
            assertThat(restante.nomiEntro(Duration.ofMillis(1500))).isNotEmpty().containsOnly("battito");
        }
    }

    @Test
    @DisplayName("Alla revoca dell'account il flusso si chiude e la riconnessione riceve 401")
    void revoca() throws Exception {
        var opt = come(optEstranea);
        var flusso = apri(opt);
        assertThat(flusso.prossimo().nome()).isEqualTo("pronto");

        var revoca = come(banco).post("/api/opt/" + optEstranea + "/revoca", null);
        assertThat(revoca.statusCode()).isBetween(200, 204);

        assertThat(flusso.chiusoDalServer()).isTrue();
        assertThat(apri(opt).stato()).isEqualTo(401);
    }

    private ClientSse come(UUID account) throws Exception {
        String email = jdbc.queryForObject("select email from utenze_account where id = ?", String.class, account);
        return new ClientSse(porta).accedi(email, PASSWORD);
    }

    private ClientSse.Flusso apri(ClientSse utente) throws Exception {
        return apri(utente, null);
    }

    private ClientSse.Flusso apri(ClientSse utente, String ultimoEvento) throws Exception {
        var flusso = utente.apriFlusso(ultimoEvento);
        aperti.add(flusso);
        return flusso;
    }
}
