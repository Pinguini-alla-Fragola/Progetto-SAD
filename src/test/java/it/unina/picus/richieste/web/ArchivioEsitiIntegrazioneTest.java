package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.EsitoArchiviato;
import it.unina.picus.richieste.interno.dominio.FiltroArchivio;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.shared.SessioneDiProva;
import tools.jackson.databind.json.JsonMapper;

/**
 * Collaudo della #397 per la user story #394 «Consultare l'archivio degli esiti delle richieste»: endpoint HTTP
 * reali, login reale e PostgreSQL. Gli esiti nascono dal flusso dell'applicazione quando conta l'istante della
 * transizione; per i filtri sulle date le richieste concluse si inseriscono con dati sintetici e una data dell'esito
 * nota, comprese quelle senza data, concluse prima dello storico delle transizioni.
 */
@IntegrazionePostgresql
@Tag("issue-397")
@DisplayName("#394 Archivio degli esiti del Banco: integrazione su HTTP e PostgreSQL")
class ArchivioEsitiIntegrazioneTest {

    private static final String ARCHIVIO = "/api/richieste/archivio";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private RichiestaRepository repository;

    @Autowired
    private TransactionTemplate transazioni;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();

    private long accoglienza;
    private long orientamento;
    private UUID banco;
    private UUID aurora;
    private UUID borea;
    private UUID erogatrice;
    private UUID operatore;

    @BeforeEach
    void preparaAttori() {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();

        accoglienza = dati.misura("M01");
        orientamento = dati.misura("M02");
        banco = dati.banco("Banco di prova");
        aurora = dati.opt("OPT Aurora", "napoli");
        borea = dati.opt("OPT Borea", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(erogatrice, accoglienza);
        operatore = dati.operatore("Operatore di prova", "INTERNO_BANCO", "napoli", false);
    }

    // ------------------------------------------------------------------ contenuto

    @Test
    @DisplayName("Compaiono solo le richieste con esito, con misura, OPT, esito e data; nessun dato degli assistiti")
    void soloLeRichiesteConEsito() throws Exception {
        dati.richiesta(aurora, accoglienza, "napoli", "CREATA", Instant.parse("2030-01-01T09:00:00Z"));
        dati.richiesta(aurora, accoglienza, "napoli", "PRESA_IN_CARICO", Instant.parse("2030-01-01T09:00:00Z"));
        UUID confermata = esito(aurora, accoglienza, "CONFERMATA", "2030-03-10T10:00:00Z");
        UUID rifiutata = esito(borea, orientamento, "RIFIUTATA", "2030-03-11T10:00:00Z");
        UUID annullata = esito(borea, accoglienza, "ANNULLATA", "2030-03-12T10:00:00Z");

        come(banco).get(ARCHIVIO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(3))
                .andExpect(jsonPath("$.elementi[*].richiesta.id",
                        containsInAnyOrder(confermata.toString(), rifiutata.toString(), annullata.toString())))
                .andExpect(jsonPath("$.elementi[0].richiesta.id").value(annullata.toString()))
                .andExpect(jsonPath("$.elementi[0].richiesta.stato").value("ANNULLATA"))
                .andExpect(jsonPath("$.elementi[0].richiesta.nomeMisura").value("Accoglienza e ascolto"))
                .andExpect(jsonPath("$.elementi[0].optRichiedente").value("OPT Borea"))
                .andExpect(jsonPath("$.elementi[0].esitoIl").isNotEmpty())
                .andExpect(jsonPath("$.elementi[0].titolareId").doesNotExist())
                .andExpect(jsonPath("$.elementi[0].richiesta.description").doesNotExist())
                .andExpect(content().string(not(containsString("Descrizione sintetica riservata"))));
    }

    @Test
    @DisplayName("La data dell'esito è quella della transizione; l'annullamento dopo la conferma la sostituisce")
    void laDataDellEsitoVieneDallaTransizione() throws Exception {
        UUID rifiutata = richiestaInProgrammazione();
        come(banco).post("/api/richieste/{id}/rifiuta", null, rifiutata).andExpect(status().isOk());
        UUID annullataDopoConferma = richiestaInProgrammazione();
        come(banco).post("/api/richieste/{id}/conferma", json(accordo()), annullataDopoConferma)
                .andExpect(status().isOk());
        Instant conferma = esitoSalvato(annullataDopoConferma);
        come(banco).post("/api/richieste/{id}/annullamento", json(Map.of("motivo", "Annullata per prova")),
                annullataDopoConferma).andExpect(status().isOk());

        assertSoftly(softly -> {
            softly.assertThat(esitoSalvato(rifiutata)).isEqualTo(transizione(rifiutata, "RIFIUTATA"));
            softly.assertThat(esitoSalvato(annullataDopoConferma))
                    .isEqualTo(transizione(annullataDopoConferma, "ANNULLATA"));
            softly.assertThat(esitoSalvato(annullataDopoConferma)).isNotEqualTo(conferma);
        });
        come(banco).get(ARCHIVIO + "?esito=annullata")
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.elementi[0].richiesta.id").value(annullataDopoConferma.toString()))
                .andExpect(jsonPath("$.elementi[0].statoPrimaAnnullamento").value("CONFERMATA"));
        come(banco).get(ARCHIVIO + "?esito=confermata").andExpect(jsonPath("$.totale").value(0));
    }

    // ------------------------------------------------------------------ pannello dell'esito

    @Test
    @DisplayName("Il pannello della confermata dice dopo quanto e con quanti erogatori, con appuntamento e referente")
    void riepilogoDellaConfermata() throws Exception {
        UUID confermata = richiestaInProgrammazione();
        come(banco).post("/api/richieste/{id}/conferma", json(accordo()), confermata).andExpect(status().isOk());

        come(banco).get("/api/richieste/{id}/esito", confermata)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("CONFERMATA"))
                .andExpect(jsonPath("$.nomeMisura").value("Accoglienza e ascolto"))
                .andExpect(jsonPath("$.optRichiedente").value("OPT Aurora"))
                .andExpect(jsonPath("$.tipoDestinatario").value("PERSONA"))
                .andExpect(jsonPath("$.esitoIl").isNotEmpty())
                .andExpect(jsonPath("$.giorniAllEsito").value(0))
                .andExpect(jsonPath("$.erogatoriContattati").value(1))
                .andExpect(jsonPath("$.erogatore").value("OPT erogatrice"))
                .andExpect(jsonPath("$.appuntamento.luogo").value("Sede di prova"))
                .andExpect(jsonPath("$.appuntamento.aDistanza").value(false))
                .andExpect(jsonPath("$.referente.nome").value("Referente Sintetico"))
                .andExpect(jsonPath("$.referente.telefono").value("+39 081 000 0000"))
                .andExpect(jsonPath("$.autore").doesNotExist())
                .andExpect(content().string(not(containsString("Descrizione sintetica riservata"))));
    }

    @Test
    @DisplayName("Il pannello dell'annullata dice chi l'ha annullata, il motivo e da dove; senza appuntamento è vuoto")
    void riepilogoDellAnnullata() throws Exception {
        UUID annullata = richiestaInProgrammazione();
        come(banco).post("/api/richieste/{id}/annullamento", json(Map.of("motivo", "Annullata per prova")),
                annullata).andExpect(status().isOk());

        come(banco).get("/api/richieste/{id}/esito", annullata)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stato").value("ANNULLATA"))
                .andExpect(jsonPath("$.autore").value("BANCO"))
                .andExpect(jsonPath("$.motivo").value("Annullata per prova"))
                .andExpect(jsonPath("$.statoPrimaAnnullamento").value("IN_PROGRAMMAZIONE"))
                .andExpect(jsonPath("$.appuntamento").doesNotExist())
                .andExpect(jsonPath("$.referente").doesNotExist());
    }

    @Test
    @DisplayName("Il pannello dell'esito è del Banco e solo per le richieste concluse")
    void riepilogoSoloPerIlBancoEConclusa() throws Exception {
        UUID inCorso = richiestaInProgrammazione();

        come(banco).get("/api/richieste/{id}/esito", inCorso).andExpect(status().isConflict());
        come(aurora).get("/api/richieste/{id}/esito", inCorso).andExpect(status().isForbidden());
        come(banco).get("/api/richieste/{id}/esito", UUID.randomUUID()).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ ricerca e filtri

    @Test
    @DisplayName("La ricerca per misura o organizzazione si combina con esito e intervallo di date")
    void filtriCombinati() throws Exception {
        UUID auroraMarzo = esito(aurora, accoglienza, "CONFERMATA", "2030-03-10T10:00:00Z");
        UUID auroraAprile = esito(aurora, orientamento, "CONFERMATA", "2030-04-10T10:00:00Z");
        UUID auroraRifiutata = esito(aurora, accoglienza, "RIFIUTATA", "2030-03-11T10:00:00Z");
        UUID boreaMarzo = esito(borea, accoglienza, "CONFERMATA", "2030-03-12T10:00:00Z");

        assertTrova("?testo=aurora", auroraMarzo, auroraAprile, auroraRifiutata);
        assertTrova("?testo=orientamento", auroraAprile);
        assertTrova("?testo=ascolto borea", boreaMarzo);
        assertTrova("?esito=rifiutata", auroraRifiutata);
        assertTrova("?dal=2030-03-11&al=2030-03-31", auroraRifiutata, boreaMarzo);
        assertTrova("?testo=aurora&esito=confermata&dal=2030-03-01&al=2030-03-31", auroraMarzo);
        assertTrova("?testo=inesistente");
    }

    @Test
    @DisplayName("Le pillole contano ogni esito con le stesse parole e lo stesso periodo, qualunque sia quello scelto")
    void conteggiPerLePillole() throws Exception {
        esito(aurora, accoglienza, "CONFERMATA", "2030-03-10T10:00:00Z");
        esito(aurora, orientamento, "CONFERMATA", "2030-04-10T10:00:00Z");
        esito(aurora, accoglienza, "RIFIUTATA", "2030-03-11T10:00:00Z");
        esito(borea, accoglienza, "ANNULLATA", "2030-03-12T10:00:00Z");

        come(banco).get(ARCHIVIO + "?esito=rifiutata")
                .andExpect(jsonPath("$.totale").value(1))
                .andExpect(jsonPath("$.conteggi.tutti").value(4))
                .andExpect(jsonPath("$.conteggi.confermate").value(2))
                .andExpect(jsonPath("$.conteggi.rifiutate").value(1))
                .andExpect(jsonPath("$.conteggi.annullate").value(1));
        come(banco).get(ARCHIVIO + "?testo=aurora&dal=2030-03-01&al=2030-03-31&esito=annullata")
                .andExpect(jsonPath("$.totale").value(0))
                .andExpect(jsonPath("$.conteggi.tutti").value(2))
                .andExpect(jsonPath("$.conteggi.confermate").value(1))
                .andExpect(jsonPath("$.conteggi.rifiutate").value(1))
                .andExpect(jsonPath("$.conteggi.annullate").value(0));
        come(banco).get(ARCHIVIO + "?testo=inesistente")
                .andExpect(jsonPath("$.totale").value(0))
                .andExpect(jsonPath("$.conteggi.tutti").value(0));
    }

    @Test
    @DisplayName("I giorni del periodo sono giorni interi in ora di Roma, primo e ultimo compresi")
    void limitiDelPeriodoInOraDiRoma() throws Exception {
        // 00:30 del 15 marzo a Roma e 23:59:59 del 14 marzo a Roma
        UUID dopoMezzanotte = esito(aurora, accoglienza, "CONFERMATA", "2030-03-14T23:30:00Z");
        UUID primaDiMezzanotte = esito(borea, accoglienza, "RIFIUTATA", "2030-03-14T22:59:59Z");

        assertTrova("?dal=2030-03-15&al=2030-03-15", dopoMezzanotte);
        assertTrova("?al=2030-03-14", primaDiMezzanotte);
        assertTrova("?dal=2030-03-14&al=2030-03-14", primaDiMezzanotte);
    }

    @Test
    @DisplayName("Ordine e pagine stabili; gli esiti senza data sono i più vecchi e restano fuori da ogni periodo")
    void ordineEPaginazione() throws Exception {
        UUID primo = esito(aurora, accoglienza, "CONFERMATA", "2030-03-10T10:00:00Z");
        UUID secondo = esito(aurora, accoglienza, "RIFIUTATA", "2030-03-11T10:00:00Z");
        UUID terzo = esito(borea, accoglienza, "ANNULLATA", "2030-03-12T10:00:00Z");
        UUID senzaData = conclusa(borea, accoglienza, "CONFERMATA");

        come(banco).get(ARCHIVIO + "?dimensione=2")
                .andExpect(jsonPath("$.totale").value(4))
                .andExpect(jsonPath("$.elementi[0].richiesta.id").value(terzo.toString()))
                .andExpect(jsonPath("$.elementi[1].richiesta.id").value(secondo.toString()));
        come(banco).get(ARCHIVIO + "?dimensione=2&pagina=1")
                .andExpect(jsonPath("$.elementi[0].richiesta.id").value(primo.toString()))
                .andExpect(jsonPath("$.elementi[1].richiesta.id").value(senzaData.toString()))
                .andExpect(jsonPath("$.elementi[1].esitoIl").doesNotExist());
        come(banco).get(ARCHIVIO + "?ordine=meno-recenti&dimensione=2")
                .andExpect(jsonPath("$.elementi[0].richiesta.id").value(senzaData.toString()))
                .andExpect(jsonPath("$.elementi[1].richiesta.id").value(primo.toString()));
        assertTrova("?dal=2000-01-01", primo, secondo, terzo);
    }

    static Stream<Arguments> parametriNonValidi() {
        return Stream.of(
                Arguments.of("?esito=creata", "esito"),
                Arguments.of("?esito=in_programmazione", "esito"),
                Arguments.of("?dal=2030-02-30", "dal"),
                Arguments.of("?al=14/03/2030", "al"),
                Arguments.of("?dal=2030-03-15&al=2030-03-14", "al"),
                Arguments.of("?ordine=casuale", "ordine"),
                Arguments.of("?dimensione=0", "dimensione"));
    }

    @ParameterizedTest(name = "{0}: 400 su «{1}»")
    @MethodSource("parametriNonValidi")
    void parametriNonValidi(String parametri, String campo) throws Exception {
        come(banco).get(ARCHIVIO + parametri)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campi", hasKey(campo)));
    }

    // ------------------------------------------------------------------ accessi, dettaglio e conservazione

    @Test
    @DisplayName("OPT e Operatore non accedono all'archivio")
    void accessoRiservatoAlBanco() throws Exception {
        esito(aurora, accoglienza, "CONFERMATA", "2030-03-10T10:00:00Z");

        for (UUID account : List.of(aurora, operatore)) {
            come(account).get(ARCHIVIO).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("Dal risultato si apre il dettaglio e si torna alla scheda Archivio")
    void ritornoDalDettaglioAllArchivio() throws Exception {
        UUID confermata = esito(aurora, accoglienza, "CONFERMATA", "2030-03-10T10:00:00Z");

        come(banco).get("/richieste/{id}?da=archivio", confermata)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/banco/dashboard?vista=archivio#richieste")));
        come(aurora).get("/richieste/{id}?da=archivio", confermata)
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("vista=archivio"))));
    }

    @Test
    @DisplayName("Le richieste inviate prima della scadenza dei dati restano fuori da elenco, totale e filtri")
    void conservazioneDeiDati() {
        // Aurora ha i dati scaduti fino al 1° febbraio: la richiesta inviata prima resta fuori, quella inviata dopo
        // (per esempio dopo una riattivazione) compare; Borea non ha dati scaduti.
        UUID scaduta = esito(aurora, accoglienza, "RIFIUTATA", "2030-03-10T10:00:00Z");
        UUID dopoLaRiattivazione = esito(aurora, orientamento, "RIFIUTATA", "2030-04-10T10:00:00Z");
        jdbc.update("update richieste set inviata_il = ? where id = ?",
                Timestamp.from(Instant.parse("2030-04-01T09:00:00Z")), dopoLaRiattivazione);
        UUID diBorea = esito(borea, accoglienza, "ANNULLATA", "2030-03-11T10:00:00Z");
        Map<UUID, Instant> scadenze = Map.of(aurora, Instant.parse("2030-02-01T00:00:00Z"));

        assertArchivio(filtro(null, null, null, scadenze), List.of(dopoLaRiattivazione, diBorea));
        assertArchivio(filtro("RIFIUTATA", null, null, scadenze), List.of(dopoLaRiattivazione));
        assertArchivio(filtro(null, "2030-03-01T00:00:00Z", "2030-04-01T00:00:00Z", scadenze), List.of(diBorea));
        // senza dati scaduti la stessa ricerca mostra anche la richiesta di Aurora
        assertArchivio(filtro("RIFIUTATA", null, null, Map.of()), List.of(dopoLaRiattivazione, scaduta));
    }

    @Test
    @DisplayName("Dopo revoca e riattivazione decise da Utenze restano fuori le richieste con dati scaduti, non le nuove")
    void conservazioneDecisaDaUtenze() throws Exception {
        UUID cora = dati.opt("OPT Cora", "napoli");
        inviataEConclusa(aurora, accoglienza, "RIFIUTATA", Instant.parse("2019-05-10T10:00:00Z"));
        inviataEConclusa(borea, accoglienza, "ANNULLATA", Instant.parse("2019-06-10T10:00:00Z"));
        UUID diCora = inviataEConclusa(cora, accoglienza, "RIFIUTATA", Instant.parse("2019-07-10T10:00:00Z"));
        // Aurora resta revocata; Borea torna attiva dopo la scadenza e invia una richiesta nuova.
        revocataDaSeiAnni(aurora);
        revocataDaSeiAnni(borea);
        come(banco).post("/api/opt/{id}/riattiva", null, borea).andExpect(status().isOk());
        Instant riattivazione = jdbc.queryForObject("select dati_scaduti_fino_a from utenze_account where id = ?",
                Timestamp.class, borea).toInstant();
        UUID nuovaDiBorea = inviataEConclusa(borea, orientamento, "RIFIUTATA", riattivazione.plusSeconds(1));

        assertTrova("", diCora, nuovaDiBorea);
        assertTrova("?esito=rifiutata", diCora, nuovaDiBorea);
        assertTrova("?esito=annullata");
        assertTrova("?testo=aurora");
        assertTrova("?testo=borea", nuovaDiBorea);
    }

    private static FiltroArchivio filtro(String esito, String dal, String al, Map<UUID, Instant> scadenze) {
        return new FiltroArchivio(new FiltroRichieste(esito == null ? null : StatoRichiesta.valueOf(esito), List.of(),
                true), dal == null ? null : Instant.parse(dal), al == null ? null : Instant.parse(al), scadenze);
    }

    /** Elenco e totale letti come li legge il servizio dell'archivio, dall'esito più recente. */
    private void assertArchivio(FiltroArchivio filtro, List<UUID> attese) {
        List<UUID> trovate = transazioni.execute(stato -> repository.archivioEsiti(filtro, Paginazione.PRIMA)
                .stream().map(EsitoArchiviato::richiesta).map(r -> r.id()).toList());
        long contate = transazioni.execute(stato -> repository.contaArchivioPerEsito(filtro)).values().stream()
                .mapToLong(Long::longValue).sum();

        assertThat(trovate).isEqualTo(attese);
        assertThat(contate).isEqualTo(attese.size());
    }

    // ------------------------------------------------------------------ passi e verifiche

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    /** Richiesta conclusa con l'esito all'istante indicato. */
    private UUID esito(UUID titolare, long misura, String stato, String istante) {
        UUID id = conclusa(titolare, misura, stato);
        jdbc.update("update richieste set esito_il = ? where id = ?", Timestamp.from(Instant.parse(istante)), id);
        return id;
    }

    /** Richiesta inviata e conclusa nello stesso istante, per i confronti con la conservazione dei dati. */
    private UUID inviataEConclusa(UUID titolare, long misura, String stato, Instant istante) {
        UUID id = esito(titolare, misura, stato, istante.toString());
        jdbc.update("update richieste set inviata_il = ? where id = ?", Timestamp.from(istante), id);
        return id;
    }

    /** Revoca dal Banco, poi la riporta a sei anni fa: i dati dell'OPT sono oltre la conservazione. */
    private void revocataDaSeiAnni(UUID opt) throws Exception {
        come(banco).post("/api/opt/{id}/revoca", null, opt).andExpect(status().isOk());
        jdbc.update("update utenze_account set revocato_il = revocato_il - interval '6 years' where id = ?", opt);
    }

    /** Una richiesta confermata porta con sé l'accordo, come chiede il vincolo sullo stato. */
    private UUID conclusa(UUID titolare, long misura, String stato) {
        return "CONFERMATA".equals(stato)
                ? dati.appuntamento(titolare, misura, erogatrice, Instant.parse("2030-06-01T09:00:00Z"), stato)
                : dati.richiesta(titolare, misura, "napoli", stato, Instant.parse("2030-01-01T09:00:00Z"));
    }

    private UUID richiestaInProgrammazione() throws Exception {
        String invio = json(Map.of("misuraId", accoglienza, "tipoDestinatario", "PERSONA", "comuneCodice", "napoli",
                "description", "Descrizione sintetica riservata"));
        UUID id = UUID.fromString(JsonPath.read(come(aurora).post("/api/richieste", invio)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"));
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, id).andExpect(status().isOk());
        UUID contatto = UUID.fromString(JsonPath.read(come(banco).post("/api/richieste/{id}/contatti",
                        json(Map.of("erogatoreId", erogatrice.toString(), "ambito", "STESSO_COMUNE")), id)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"));
        come(erogatrice).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isOk());
        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto)
                .andExpect(status().isOk());
        return id;
    }

    private static Map<String, Object> accordo() {
        return Map.of("modalita", "IN_PRESENZA", "dataOra", "2030-03-14T10:30", "luogo", "Sede di prova",
                "nomeReferente", "Referente", "cognomeReferente", "Sintetico", "telefonoReferente", "+39 081 000 0000");
    }

    private static String json(Map<String, ?> campi) {
        return JSON.writeValueAsString(campi);
    }

    private Instant esitoSalvato(UUID richiestaId) {
        return jdbc.queryForObject("select esito_il from richieste where id = ?", Timestamp.class, richiestaId)
                .toInstant();
    }

    private Instant transizione(UUID richiestaId, String stato) {
        return jdbc.queryForObject("""
                select max(avvenuta_il) from richieste_transizioni where richiesta_id = ? and stato_a = ?
                """, Timestamp.class, richiestaId, stato).toInstant();
    }

    private void assertTrova(String parametri, UUID... attese) throws Exception {
        String risposta = come(banco).get(ARCHIVIO + parametri)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totale").value(attese.length))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> trovate = JsonPath.read(risposta, "$.elementi[*].richiesta.id");
        assertThat(trovate.stream().sorted().toList())
                .as(parametri).isEqualTo(Stream.of(attese).map(UUID::toString).sorted().toList());
    }
}
