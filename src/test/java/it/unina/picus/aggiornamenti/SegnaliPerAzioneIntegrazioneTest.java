package it.unina.picus.aggiornamenti;

import static it.unina.picus.shared.OrariOfferta.singola;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.aggiornamenti.interno.applicazione.CanaleDiProva;
import it.unina.picus.aggiornamenti.interno.applicazione.Connessione;
import it.unina.picus.aggiornamenti.interno.applicazione.Messaggio;
import it.unina.picus.aggiornamenti.interno.applicazione.RegistroConnessioni;
import it.unina.picus.shared.AccessoDiProva;
import it.unina.picus.shared.DatiSintetici;
import it.unina.picus.shared.IntegrazionePostgresql;
import it.unina.picus.shared.SessioneDiProva;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

import tools.jackson.databind.json.JsonMapper;

/**
 * Chi riceve quale segnale dopo ogni comando (#440, tabella dei destinatari della proposta SSE). I comandi passano
 * da HTTP, login e PostgreSQL reali; ogni account ha una connessione aperta nel registro e il test confronta gli
 * eventi arrivati, compreso l'account estraneo che non riceve nulla. Un comando respinto non segnala niente.
 */
@IntegrazionePostgresql
@Tag("task-442")
@DisplayName("#440 Segnali dopo il commit: destinatari per ogni azione")
class SegnaliPerAzioneIntegrazioneTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private RegistroConnessioni registro;

    private DatiSintetici dati;
    private AccessoDiProva accesso;
    private final Map<UUID, SessioneDiProva> sessioni = new HashMap<>();
    private final Map<UUID, CanaleDiProva> canali = new LinkedHashMap<>();
    private final Map<UUID, Connessione> connessioni = new HashMap<>();

    private long misuraId;
    private UUID banco;
    private UUID secondoBanco;
    private UUID titolare;
    private UUID erogatrice;
    private UUID optEstranea;
    private UUID operatoreEstraneo;

    @BeforeEach
    void preparaAttoriEConnessioni() throws Exception {
        dati = new DatiSintetici(jdbc);
        dati.svuota();
        accesso = new AccessoDiProva(mvc, jdbc, encoder);
        sessioni.clear();
        canali.clear();
        connessioni.clear();
        misuraId = dati.misura("M01");
        banco = dati.banco("Banco di prova");
        secondoBanco = dati.banco("Secondo account del Banco");
        titolare = dati.opt("OPT titolare", "napoli");
        erogatrice = dati.opt("OPT erogatrice", "napoli");
        dati.offerta(erogatrice, misuraId);
        optEstranea = dati.opt("OPT estranea", "napoli");
        operatoreEstraneo = dati.operatore("Operatore estraneo", "INTERNO_BANCO", "napoli", false);
        collega(banco, RuoloUtente.BANCO);
        collega(secondoBanco, RuoloUtente.BANCO);
        collega(titolare, RuoloUtente.OPT);
        collega(erogatrice, RuoloUtente.OPT);
        collega(optEstranea, RuoloUtente.OPT);
        collega(operatoreEstraneo, RuoloUtente.OPERATORE);
    }

    @AfterEach
    void scollega() {
        canali.values().forEach(CanaleDiProva::chiudi);
        registro.chiudiAccount(banco);
        registro.chiudiAccount(secondoBanco);
        registro.chiudiAccount(titolare);
        registro.chiudiAccount(erogatrice);
        registro.chiudiAccount(optEstranea);
        registro.chiudiAccount(operatoreEstraneo);
    }

    @Test
    @DisplayName("Invio e presa in carico: ogni account del Banco e la titolare rileggono la richiesta")
    void invioEPresaInCarico() throws Exception {
        UUID richiesta = invia();
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                titolare, Set.of(richieste(richiesta))));

        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                titolare, Set.of(richieste(richiesta))));
    }

    @Test
    @DisplayName("Contatto e risposta: l'erogatore rilegge i suoi contatti, il Banco la richiesta e le notifiche")
    void contattoERisposta() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta);
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                erogatrice, Set.of(contatti(contatto), notifiche())));

        come(erogatrice).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta), notifiche()),
                secondoBanco, Set.of(richieste(richiesta), notifiche()),
                erogatrice, Set.of(contatti(contatto))));
    }

    @Test
    @DisplayName("Assegnazione, proposta e conferma: Banco, titolare ed erogatore assegnato, ciascuno per la sua parte")
    void assegnazionePropostaEConferma() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta);
        come(erogatrice).post("/api/contatti-disponibilita/{id}/risposta", "{\"disponibile\": true}", contatto)
                .andExpect(status().isOk());
        arrivati();

        come(banco).post("/api/contatti-disponibilita/{id}/assegnazione", null, contatto).andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                titolare, Set.of(richieste(richiesta)),
                erogatrice, Set.of(richieste(richiesta))));

        come(banco).post("/api/richieste/{id}/proposte", json(Map.of("modalita", "IN_PRESENZA",
                "dataOra", "2030-03-14T10:30", "luogo", "Sede di prova")), richiesta).andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                erogatrice, Set.of(richieste(richiesta), notifiche())));

        come(banco).post("/api/richieste/{id}/conferma", json(Map.of("modalita", "IN_PRESENZA",
                "dataOra", "2030-03-14T10:30", "luogo", "Sede di prova", "nomeReferente", "Referente",
                "cognomeReferente", "Sintetico", "telefonoReferente", "+39 081 000 0000")), richiesta)
                .andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                titolare, Set.of(richieste(richiesta), notifiche()),
                erogatrice, Set.of(richieste(richiesta), notifiche())));
    }

    @Test
    @DisplayName("Annullamento della titolare: il contatto in attesa si ritira e chi annulla non riceve la notifica")
    void annullamento() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta);
        arrivati();

        come(titolare).post("/api/richieste/{id}/annullamento", "{\"motivo\": \"Motivo sintetico\"}", richiesta)
                .andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta), notifiche()),
                secondoBanco, Set.of(richieste(richiesta), notifiche()),
                titolare, Set.of(richieste(richiesta)),
                erogatrice, Set.of(contatti(contatto), notifiche())));
    }

    @Test
    @DisplayName("Ritiro del contatto e rifiuto della richiesta")
    void ritiroERifiuto() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        UUID contatto = interpella(richiesta);
        arrivati();

        come(banco).post("/api/richieste/{id}/contatti/{contatto}/ritiro", null, richiesta, contatto)
                .andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                erogatrice, Set.of(contatti(contatto), notifiche())));

        jdbc.update("update catalogo_offerte_opt set attiva = false where opt_id = ?", erogatrice);
        come(banco).post("/api/richieste/{id}/rifiuta", null, richiesta).andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(richieste(richiesta)),
                secondoBanco, Set.of(richieste(richiesta)),
                titolare, Set.of(richieste(richiesta), notifiche())));
    }

    @Test
    @DisplayName("Comunicazione, conferma di lettura e notifiche lette: destinatari, Banco e altre schede")
    void comunicazioniENotifiche() throws Exception {
        String inviata = come(banco).post("/api/comunicazioni", json(Map.of("titolo", "Titolo di prova",
                "contenuto", "Contenuto di prova", "destinatariTipo", "TUTTE_LE_OPT")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        UUID comunicazione = UUID.fromString(JsonPath.read(inviata, "$.id"));
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(comunicazioni(comunicazione)),
                secondoBanco, Set.of(comunicazioni(comunicazione)),
                titolare, Set.of(comunicazioni(comunicazione), notifiche()),
                erogatrice, Set.of(comunicazioni(comunicazione), notifiche()),
                optEstranea, Set.of(comunicazioni(comunicazione), notifiche())));

        come(titolare).post("/api/comunicazioni/{id}/ricezione", null, comunicazione).andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(comunicazioni(comunicazione)),
                secondoBanco, Set.of(comunicazioni(comunicazione)),
                titolare, Set.of(comunicazioni(comunicazione), notifiche())));

        come(erogatrice).post("/api/notifiche/lettura", null).andExpect(status().isOk());
        Map<UUID, Set<Messaggio>> dopoLaLettura = arrivati();
        // nel frattempo il lavoro degli avvisi email può aver registrato esiti: il Banco rilegge la comunicazione
        assertThat(dopoLaLettura.getOrDefault(banco, Set.of())).isSubsetOf(comunicazioni(comunicazione));
        dopoLaLettura.keySet().removeAll(Set.of(banco, secondoBanco));
        assertThat(dopoLaLettura).isEqualTo(Map.of(erogatrice, Set.of(notifiche())));
    }

    @Test
    @DisplayName("Un comando respinto non segnala nulla: la transazione si annulla")
    void comandoRespinto() throws Exception {
        UUID richiesta = inviaEPrendiInCarico();
        arrivati();

        come(secondoBanco).post("/api/richieste/{id}/presa-in-carico", null, richiesta)
                .andExpect(status().isConflict());

        assertThat(arrivati()).isEmpty();
    }

    @Test
    @DisplayName("Ogni operazione registrata segnala il registro a tutti gli account del Banco, a nessun altro")
    void registroDelleOperazioni() throws Exception {
        UUID richiesta = invia();
        arrivati();

        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());

        Map<UUID, Set<Messaggio>> soloRegistro = arrivati(Set.of("battito", "richieste"));
        assertThat(soloRegistro).isEqualTo(Map.of(
                banco, Set.of(new Messaggio("registro", null)),
                secondoBanco, Set.of(new Messaggio("registro", null))));
    }

    @Test
    @DisplayName("Una misura nuova segnala il catalogo a tutti; un'offerta dichiarata al Banco e alla sola OPT")
    void catalogoEOfferte() throws Exception {
        come(banco).post("/api/catalogo/misure", json(Map.of("codice", "M77", "nome", "Misura nuova",
                "descrizione", "Descrizione della misura nuova")))
                .andExpect(status().isCreated());
        Messaggio catalogo = new Messaggio("catalogo", null);
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(catalogo), secondoBanco, Set.of(catalogo), titolare, Set.of(catalogo),
                erogatrice, Set.of(catalogo), optEstranea, Set.of(catalogo), operatoreEstraneo, Set.of(catalogo)));

        come(titolare).put("/api/catalogo/offerte-opt/misure/{id}", singola(false),
                misuraId).andExpect(status().isNoContent());
        Messaggio offerta = new Messaggio("catalogo", titolare);
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(offerta), secondoBanco, Set.of(offerta), titolare, Set.of(offerta)));
    }

    @Test
    @DisplayName("Il profilo cambiato dall'OPT segnala le utenze al Banco e alla stessa OPT, non alle altre")
    void profiloOpt() throws Exception {
        come(titolare).put("/api/opt/profilo", json(Map.of("nome", "Anna", "cognome", "Russo", "telefono",
                "081 555 0123"))).andExpect(status().isOk());

        Messaggio utenze = new Messaggio("utenze", titolare);
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(utenze), secondoBanco, Set.of(utenze), titolare, Set.of(utenze)));
    }

    @Test
    @DisplayName("Le rettifiche aperte segnalano le impostazioni al Banco e il monitoraggio alle OPT;"
            + " privacy e conferma di lettura al Banco")
    void impostazioni() throws Exception {
        String regola = come(banco).get("/api/monitoraggio/configurazione-opt").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> apertura = new HashMap<>();
        apertura.put("correzioniAbilitate", true);
        apertura.put("scadenzaCorrezioni", null);
        apertura.put("versioneRecord", JsonPath.read(regola, "$.versioneRecord"));
        come(banco).put("/api/monitoraggio/configurazione-opt", json(apertura)).andExpect(status().isOk());

        Messaggio impostazioni = new Messaggio("impostazioni", null);
        Messaggio monitoraggio = new Messaggio("monitoraggio", null);
        assertThat(arrivati()).isEqualTo(Map.of(
                banco, Set.of(impostazioni), secondoBanco, Set.of(impostazioni), titolare, Set.of(monitoraggio),
                erogatrice, Set.of(monitoraggio), optEstranea, Set.of(monitoraggio)));

        String privacy = come(banco).get("/api/richieste/privacy").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        come(banco).put("/api/richieste/privacy", json(Map.of("oscuramentoAttivo", false,
                "versioneRecord", JsonPath.read(privacy, "$.versioneRecord")))).andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(banco, Set.of(impostazioni), secondoBanco, Set.of(impostazioni)));

        String lettura = come(banco).get("/api/comunicazioni/lettura").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        come(banco).put("/api/comunicazioni/lettura", json(Map.of("confermaAllApertura", true,
                "versioneRecord", JsonPath.read(lettura, "$.versioneRecord")))).andExpect(status().isOk());
        assertThat(arrivati()).isEqualTo(Map.of(banco, Set.of(impostazioni), secondoBanco, Set.of(impostazioni)));
    }

    private void collega(UUID account, RuoloUtente ruolo) throws InterruptedException {
        CanaleDiProva canale = new CanaleDiProva();
        Optional<Connessione> connessione =
                registro.apri(new IdentitaAutenticata(account, ruolo), new MockHttpSession(), canale);
        assertThat(connessione).isPresent();
        assertThat(canale.prossimo().evento()).isEqualTo("pronto");
        canali.put(account, canale);
        connessioni.put(account, connessione.orElseThrow());
    }

    /**
     * Eventi arrivati a ogni account dall'ultima lettura, solo per chi ne ha ricevuti. Non contano i battiti né il
     * segnale del registro delle operazioni, che il Banco riceve dopo ogni azione registrata (verificato a parte).
     *
     * <p>I segnali si accodano alle connessioni in modo sincrono al commit, prima della risposta HTTP, e quelli dei
     * lavori in secondo piano al commit del loro giro: finiti i giri, il recinto di ogni canale raccoglie l'insieme
     * completo senza finestre di tempo.</p>
     */
    private Map<UUID, Set<Messaggio>> arrivati() throws InterruptedException {
        return arrivati(Set.of("battito", "registro"));
    }

    private Map<UUID, Set<Messaggio>> arrivati(Set<String> ignorati) throws InterruptedException {
        DatiSintetici.attendiQuiete();
        Map<UUID, Set<Messaggio>> perAccount = new HashMap<>();
        for (var voce : canali.entrySet()) {
            Set<Messaggio> eventi = voce.getValue().arrivatiFinoAlRecinto(connessioni.get(voce.getKey())).stream()
                    .filter(messaggio -> !ignorati.contains(messaggio.evento())).collect(Collectors.toSet());
            if (!eventi.isEmpty()) {
                perAccount.put(voce.getKey(), eventi);
            }
        }
        return perAccount;
    }

    private UUID invia() throws Exception {
        String creata = come(titolare).post("/api/richieste", json(Map.of("misuraId", misuraId,
                "tipoDestinatario", "PERSONA", "comuneCodice", "napoli", "description", "Descrizione di prova")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(JsonPath.read(creata, "$.id"));
    }

    private UUID inviaEPrendiInCarico() throws Exception {
        UUID richiesta = invia();
        come(banco).post("/api/richieste/{id}/presa-in-carico", null, richiesta).andExpect(status().isOk());
        arrivati();
        return richiesta;
    }

    private UUID interpella(UUID richiesta) throws Exception {
        String creato = come(banco).post("/api/richieste/{id}/contatti",
                        json(Map.of("erogatoreId", erogatrice.toString(), "ambito", "STESSO_COMUNE")), richiesta)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(JsonPath.read(creato, "$.id"));
    }

    private SessioneDiProva come(UUID account) throws Exception {
        SessioneDiProva sessione = sessioni.get(account);
        if (sessione == null) {
            sessione = accesso.accedi(account);
            sessioni.put(account, sessione);
        }
        return sessione;
    }

    private static Messaggio richieste(UUID id) {
        return new Messaggio("richieste", id);
    }

    private static Messaggio contatti(UUID id) {
        return new Messaggio("contatti", id);
    }

    private static Messaggio comunicazioni(UUID id) {
        return new Messaggio("comunicazioni", id);
    }

    private static Messaggio notifiche() {
        return new Messaggio("notifiche", null);
    }

    private static String json(Map<String, Object> campi) {
        return JSON.writeValueAsString(campi);
    }
}
