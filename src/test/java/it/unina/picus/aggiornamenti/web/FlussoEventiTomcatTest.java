package it.unina.picus.aggiornamenti.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazioneTomcat;

/**
 * Il flusso {@code GET /api/eventi} su Tomcat reale (#440, #439): intestazioni per i proxy, primo evento
 * {@code pronto}, segnale dopo il commit al Banco e non a un estraneo, battito, flusso sostituito oltre il limite,
 * chiusura all'uscita e alla revoca con riconnessione respinta. Il battito qui è di un secondo.
 */
@DisplayName("#440 Flusso degli aggiornamenti su Tomcat reale")
@IntegrazioneTomcat
@Tag("task-442")
@ExtendWith(OutputCaptureExtension.class)
class FlussoEventiTomcatTest {

    private static final String PASSWORD = "prova-" + UUID.randomUUID();
    private static final String DISPONIBILITA_NON_LETTE = "/api/notifiche?categoria=disponibilita&nonLette=true";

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
    private UUID altraOpt;
    private final java.util.List<ClientSse.Flusso> aperti = new java.util.ArrayList<>();

    @BeforeEach
    void preparaAccount() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        misuraId = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        titolare = dati.opt("OPT titolare", "napoli");
        altraOpt = dati.opt("Altra OPT", "napoli");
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
    @DisplayName("#439 AC1 Al segnale con il solo id il Banco ritrova la richiesta in coda e nel conteggio")
    void richiestaInviataAlBanco() throws Exception {
        var addetto = come(banco);
        var delBanco = collegato(addetto);
        var dellEstranea = collegato(come(altraOpt));

        var invio = come(titolare).post("/api/richieste", """
                {"misuraId": %d, "tipoDestinatario": "PERSONA", "comuneCodice": "napoli",
                 "description": "Descrizione di prova"}""".formatted(misuraId));
        assertThat(invio.statusCode()).as("invio della richiesta").isEqualTo(201);
        String id = JsonPath.read(invio.body(), "$.id");

        verificaSegnale(delBanco, "richieste", id);
        var coda = rileggi(addetto, "/banco/richieste/coda");
        assertThat(coda.<List<String>>read("$.elementi[*].richiesta.id")).as("coda del Banco").containsExactly(id);
        assertThat(coda.<Integer>read("$.perStato.CREATA")).as("richieste da prendere in carico").isOne();
        assertThat(rileggi(addetto, "/api/richieste/coda/nuove").<Integer>read("$.nuove"))
                .as("contatore della coda prima dell'apertura").isOne();
        // il segnale si accoda al commit, prima della risposta: se toccasse all'estranea arriverebbe prima del battito
        assertThat(dellEstranea.nomiFinoAlBattito()).as("OPT estranea").endsWith("battito").doesNotContain("richieste");
    }

    @Test
    @DisplayName("#439 AC2 Al segnale di disponibilità la OPT trova un solo contatto a cui rispondere")
    void disponibilitaInAttesa() throws Exception {
        UUID richiesta = richiestaConCandidata();
        var erogatrice = come(altraOpt);
        var flusso = collegato(erogatrice);

        String contatto = interpella(come(banco), richiesta);

        verificaSegnale(flusso, "contatti", contatto);
        var avvisi = rileggi(erogatrice, "/api/avvisi");
        assertThat(avvisi.<List<String>>read("$[?(@.tipo == 'RICHIESTA_DISPONIBILITA')].contattoId"))
                .as("contatti da rileggere").containsExactly(contatto);
        var contatti = rileggi(erogatrice, "/api/contatti-disponibilita?ids=" + contatto);
        assertThat(contatti.<List<String>>read("$[?(@.rispondibile == true)].contatto.id"))
                .as("contatti che alimentano il contatore").containsExactly(contatto);
    }

    @ParameterizedTest(name = "#439 AC2 Dopo il segnale il Banco vede la risposta {1}")
    @CsvSource({"true, DISPONIBILE", "false, NON_DISPONIBILE"})
    void rispostaAlBanco(boolean disponibile, String esito) throws Exception {
        UUID richiesta = richiestaConCandidata();
        var addetto = come(banco);
        String contatto = interpella(addetto, richiesta);
        var flusso = collegato(addetto);

        var risposta = come(altraOpt).post("/api/contatti-disponibilita/" + contatto + "/risposta",
                "{\"disponibile\":" + disponibile + "}");
        assertThat(risposta.statusCode()).as("registrazione della risposta").isEqualTo(200);

        verificaSegnale(flusso, "richieste", richiesta.toString());
        var contatti = rileggi(addetto, "/api/richieste/" + richiesta + "/contatti");
        assertThat(contatti.<List<String>>read("$[*].id")).as("contatto originario").containsExactly(contatto);
        assertThat(contatti.<String>read("$[0].esito")).as("esito letto dal Banco").isEqualTo(esito);
    }

    @Test
    @DisplayName("#439 AC3 All'arrivo di una disponibilità si aggiornano campanella ed elenco filtrato")
    void nuovaNotifica() throws Exception {
        UUID richiesta = richiestaConCandidata();
        var telefono = come(altraOpt);
        var flusso = collegato(telefono);

        String contatto = interpella(come(banco), richiesta);

        assertThat(flusso.prossimo("notifiche").dati()).as("segnale di arrivo senza dati personali").isEqualTo("{}");
        var pagina = rileggi(telefono, DISPONIBILITA_NON_LETTE);
        assertThat(pagina.<List<String>>read("$.elementi[*].contattoId")).as("nuova notifica").containsExactly(contatto);
        assertThat(nonLette(telefono)).as("campanella all'arrivo").isOne();
    }

    @Test
    @DisplayName("#439 AC3 La lettura su un secondo dispositivo riallinea campanella e filtro delle non lette")
    void letturaDaUnAltraSessione() throws Exception {
        UUID richiesta = richiestaConCandidata();
        interpella(come(banco), richiesta);
        var telefono = come(altraOpt);
        var computer = come(altraOpt);
        var flusso = collegato(telefono);
        String id = rileggi(computer, DISPONIBILITA_NON_LETTE).read("$.elementi[0].id");

        var lettura = computer.post("/api/notifiche/" + id + "/lettura", null);
        assertThat(lettura.statusCode()).as("lettura dal computer").isEqualTo(204);

        assertThat(flusso.prossimo("notifiche").dati()).as("segnale di lettura senza identificativi").isEqualTo("{}");
        assertThat(nonLette(telefono)).as("campanella dopo la lettura").isZero();
        assertThat(rileggi(telefono, DISPONIBILITA_NON_LETTE).<Integer>read("$.totale")).as("elenco filtrato").isZero();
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
        // i battiti partono insieme su tutti i flussi: le cinque attese finiscono allo stesso battito
        for (var restante : flussi.subList(1, 6)) {
            assertThat(restante.nomiFinoAlBattito()).isNotEmpty().containsOnly("battito");
        }
    }

    @Test
    @DisplayName("Alla revoca dell'account il flusso si chiude e la riconnessione riceve 401")
    void revoca() throws Exception {
        var opt = come(altraOpt);
        var flusso = apri(opt);
        assertThat(flusso.prossimo().nome()).isEqualTo("pronto");

        var revoca = come(banco).post("/api/opt/" + altraOpt + "/revoca", null);
        assertThat(revoca.statusCode()).isBetween(200, 204);

        assertThat(flusso.chiusoDalServer()).isTrue();
        assertThat(apri(opt).stato()).isEqualTo(401);
    }

    private UUID richiestaConCandidata() {
        dati.offerta(altraOpt, misuraId);
        return dati.richiesta(titolare, misuraId, "napoli", "PRESA_IN_CARICO", Instant.parse("2026-01-15T10:00:00Z"));
    }

    private String interpella(ClientSse addetto, UUID richiesta) throws Exception {
        var invio = addetto.post("/api/richieste/" + richiesta + "/contatti", """
                {"erogatoreId":"%s","ambito":"STESSO_COMUNE"}""".formatted(altraOpt));
        assertThat(invio.statusCode()).as("invio della richiesta di disponibilità").isEqualTo(201);
        return JsonPath.read(invio.body(), "$.id");
    }

    private static DocumentContext rileggi(ClientSse utente, String percorso) throws Exception {
        var risposta = utente.get(percorso);
        assertThat(risposta.statusCode()).as("GET %s", percorso).isEqualTo(200);
        return JsonPath.parse(risposta.body());
    }

    private static int nonLette(ClientSse utente) throws Exception {
        return rileggi(utente, "/api/notifiche/non-lette").read("$.nonLette", Integer.class);
    }

    private ClientSse.Flusso collegato(ClientSse utente) throws Exception {
        var flusso = apri(utente);
        assertThat(flusso.prossimo().nome()).as("flusso prima del comando").isEqualTo("pronto");
        return flusso;
    }

    private static void verificaSegnale(ClientSse.Flusso flusso, String nome, String id) throws InterruptedException {
        var segnale = flusso.prossimo(nome);
        assertThat(segnale).as("segnale %s", nome).isNotNull();
        assertThat(segnale.dati()).as("solo l'id della risorsa").isEqualTo("{\"id\":\"" + id + "\"}");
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
