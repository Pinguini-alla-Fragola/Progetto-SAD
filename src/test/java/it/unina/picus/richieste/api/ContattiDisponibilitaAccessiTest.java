package it.unina.picus.richieste.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.AccessiBlackBoxTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.shared.ScenarioAccessi.ContattoPreparato;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * #28 — CA-02: l'account interpellato (OPT o operatore del Banco) vede i soli dati minimi e risponde
 * solo al proprio contatto; le altre pratiche della richiedente restano riservate.
 *
 * <p>Tecniche: classi di equivalenza sull'attore (interpellato, altro candidato della stessa richiesta,
 * estraneo, OPT richiedente, Banco) per ciascuna tipologia di erogatore, con un controllo positivo.</p>
 *
 * <p>QS-01A: l'apertura per ID mostra al destinatario di un contatto in attesa il dettaglio
 * minimo. Il contratto {@code consultaRichiesta} per la pratica completa resta riservato.</p>
 */
@DisplayName("#28 CA-02 · Erogatore interpellato e contatto di disponibilità")
class ContattiDisponibilitaAccessiTest extends AccessiBlackBoxTest {

    /** Consultazione HTTP di un contatto ({@code ContattiDisponibilitaController}). */
    private static final String CONSULTA_CONTATTO = "/api/contatti-disponibilita/{id}";

    @Autowired
    private WebApplicationContext web;

    private static final String CONSULTA_RICHIESTA = "/api/richieste/{id}";

    @Test
    @DisplayName("QS-01A · la stessa OPT vede solo i dati della richiesta per cui è interpellata")
    void consultazioneLimitataAllaRichiestaDelContatto() throws Exception {
        ClientHttp http = new ClientHttp(web);
        Account titolare = scenario.optRichiedente();
        Account destinatario = scenario.optRichiedente();
        var prima = scenario.contattoInAttesa(titolare, destinatario);
        UUID altra = scenario.richiestaPresaInCarico(titolare);
        var sessione = http.accedi(destinatario);

        var risposta = http.esegui(get(CONSULTA_RICHIESTA, prima.richiestaId()).session(sessione));
        assertThat(risposta.getStatus()).isEqualTo(200);
        Map<String, Object> dati = JsonPath.read(risposta.getContentAsString(), "$");
        assertThat(dati).containsOnlyKeys("richiestaId", "misuraId", "nomeMisura", "tipoDestinatario", "comuneCodice")
                .containsEntry("richiestaId", prima.richiestaId().toString())
                .containsEntry("nomeMisura", prima.nomeMisura())
                .containsEntry("tipoDestinatario", "PERSONA")
                .containsEntry("comuneCodice", ScenarioAccessi.COMUNE_RICHIESTA);
        assertThat(((Number) dati.get("misuraId")).longValue()).isEqualTo(prima.misuraId());

        ClientHttp.assertDiniegoSenzaCorpo(http.esegui(get(CONSULTA_RICHIESTA, altra).session(sessione)));
        var elenco = http.esegui(get("/api/richieste").param("ids", prima.richiestaId().toString(), altra.toString())
                .session(sessione));
        assertThat(elenco.getStatus()).isEqualTo(200);
        assertThat(elenco.getContentAsString()).isEqualTo("[]");
        var autorizzata = http.esegui(get(CONSULTA_RICHIESTA, altra).session(http.accedi(titolare)));
        assertThat(autorizzata.getStatus()).isEqualTo(200);
        assertThat(autorizzata.getContentAsString()).contains(altra.toString(), titolare.id().toString());
        ClientHttp.assertNonAutenticatoSenzaDati(http.esegui(get(CONSULTA_RICHIESTA, prima.richiestaId())));

        scenario.contratto(RitiroContattiApi.class).ritiraContatto(
                scenario.banco().identita(), prima.richiestaId(), prima.contattoId());
        ClientHttp.assertDiniegoSenzaCorpo(http.esegui(get(CONSULTA_RICHIESTA, prima.richiestaId()).session(sessione)));
    }

    @ParameterizedTest(name = "QS-01A · {0} perde il dettaglio minimo dopo il rifiuto")
    @EnumSource(TipoErogatore.class)
    void unContattoStoricoNonDaAccesso(TipoErogatore tipo) throws Exception {
        ClientHttp http = new ClientHttp(web);
        Account destinatario = scenario.erogatore(tipo);
        var contatto = scenario.richiestaConContatto(scenario.optRichiedente(), destinatario);
        var sessione = http.accedi(destinatario);
        var risposta = http.esegui(get(CONSULTA_RICHIESTA, contatto.richiestaId()).session(sessione));
        assertThat(risposta.getStatus()).isEqualTo(200);

        scenario.contatti().rispondiDisponibilita(destinatario, contatto.id(), false);
        ClientHttp.assertDiniegoSenzaCorpo(http.esegui(get(CONSULTA_RICHIESTA, contatto.richiestaId()).session(sessione)));
    }

    @ParameterizedTest(name = "CA-02 · {0} interpellato consulta i dati minimi del contatto")
    @EnumSource(TipoErogatore.class)
    void interpellatoConsultaDatiMinimi(TipoErogatore tipo) {
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(tipo);
        ContattoDisponibilita contatto = scenario.richiestaConContatto(titolare, interpellato);

        DettaglioContatto dettaglio = scenario.contatti().consultaContatto(interpellato, contatto.id());

        assertThat(dettaglio.contatto().id()).isEqualTo(contatto.id());
        assertThat(dettaglio.contatto().erogatoreId()).isEqualTo(interpellato.id());
        assertThat(dettaglio.contatto().esito()).isEqualTo(EsitoContatto.IN_ATTESA);
        assertThat(dettaglio.misuraId()).isEqualTo(scenario.misura());
        assertThat(dettaglio.tipoDestinatario()).isEqualTo(TipoDestinatario.PERSONA);
        assertThat(dettaglio.comuneCodice()).isEqualTo(ScenarioAccessi.COMUNE_RICHIESTA);
    }

    @Test
    @DisplayName("CA-02 · la proiezione del contatto non espone titolare, descrizione né accordo")
    void proiezioneContattoMinima() {
        Set<String> campi = Arrays.stream(DettaglioContatto.class.getRecordComponents())
                .map(c -> c.getName()).collect(Collectors.toSet());

        assertThat(campi)
                .as("i dati minimi per valutare la disponibilità sono cambiati: rivedere QS-01A e #28")
                .isEqualTo(Set.of("contatto", "misuraId", "nomeMisura", "tipoDestinatario", "comuneCodice", "rispondibile", "assegnato"));
    }

    @Test
    @DisplayName("CA-02 · via HTTP il destinatario riceve solo i dati minimi del contatto; un estraneo riceve 403")
    void datiMinimiNellaRispostaHttp() throws Exception {
        ClientHttp http = new ClientHttp(web);
        Account titolare = scenario.optRichiedente();
        Account destinatario = scenario.optRichiedente();
        Account estraneo = scenario.optRichiedente();
        ContattoPreparato contatto = scenario.contattoInAttesa(titolare, destinatario);

        MockHttpServletRequestBuilder lettura = get(CONSULTA_CONTATTO, contatto.contattoId())
                .accept(MediaType.APPLICATION_JSON);
        http.richiediEndpointConsegnato(lettura);

        MockHttpServletResponse risposta = http.esegui(lettura.session(http.accedi(destinatario)));

        assertThat(risposta.getStatus()).isEqualTo(200);
        String json = risposta.getContentAsString();
        Map<String, Object> corpo = JsonPath.read(json, "$");
        Map<String, Object> datiContatto = JsonPath.read(json, "$.contatto");
        assertThat(corpo)
                .as("solo i campi consentiti")
                .containsOnlyKeys("contatto", "misuraId", "nomeMisura", "tipoDestinatario", "comuneCodice", "rispondibile", "assegnato");
        assertThat(datiContatto)
                .as("solo i campi consentiti del contatto")
                .containsOnlyKeys("id", "richiestaId", "erogatoreId", "ambito", "esito", "inviatoIl");
        assertThat(datiContatto.get("id")).isEqualTo(contatto.contattoId().toString());
        assertThat(datiContatto.get("erogatoreId")).isEqualTo(destinatario.id().toString());
        assertThat(datiContatto.get("esito")).isEqualTo("IN_ATTESA");
        assertThat(((Number) corpo.get("misuraId")).longValue()).isEqualTo(contatto.misuraId());
        assertThat(corpo.get("nomeMisura")).isEqualTo(contatto.nomeMisura());
        assertThat(corpo.get("comuneCodice")).isEqualTo(ScenarioAccessi.COMUNE_RICHIESTA);
        assertThat(json).as("nessun titolare").doesNotContain(titolare.id().toString());
        assertThat(json).as("nessuna descrizione").doesNotContain(ScenarioAccessi.DESCRIZIONE);

        MockHttpServletResponse negata = http.esegui(get(CONSULTA_CONTATTO, contatto.contattoId())
                .session(http.accedi(estraneo)).accept(MediaType.APPLICATION_JSON));

        ClientHttp.assertDiniegoSenzaCorpo(negata);
    }

    @ParameterizedTest(name = "CA-02 · {0} interpellato risponde al proprio contatto")
    @EnumSource(TipoErogatore.class)
    void interpellatoRispondeAlProprioContatto(TipoErogatore tipo) {
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(tipo);
        ContattoDisponibilita contatto = scenario.richiestaConContatto(titolare, interpellato);

        ContattoDisponibilita risposta =
                scenario.contatti().rispondiDisponibilita(interpellato, contatto.id(), true);

        assertThat(risposta.esito()).isEqualTo(EsitoContatto.DISPONIBILE);
        assertThat(scenario.istantanea(contatto.richiestaId()).richiesta().stato())
                .isEqualTo(StatoRichiesta.PRESA_IN_CARICO);
    }

    @ParameterizedTest(name = "CA-02 · {0} interpellato non apre il dettaglio completo della richiesta")
    @EnumSource(TipoErogatore.class)
    void interpellatoNonApreIlDettaglioCompleto(TipoErogatore tipo) {
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(tipo);
        ContattoDisponibilita contatto = scenario.richiestaConContatto(titolare, interpellato);

        assertNegatoSenzaModifiche(contatto.richiestaId(),
                () -> scenario.consultazione().consultaRichiesta(interpellato.identita(), contatto.richiestaId()));
    }

    @ParameterizedTest(name = "CA-02 · le altre pratiche della richiedente restano riservate a {0}")
    @EnumSource(TipoErogatore.class)
    void altrePraticheDellaRichiedenteRiservate(TipoErogatore tipo) {
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(tipo);
        scenario.richiestaConContatto(titolare, interpellato);
        UUID altra = scenario.richiestaCreata(titolare);

        assertNegatoSenzaModifiche(altra,
                () -> scenario.consultazione().consultaRichiesta(interpellato.identita(), altra));
    }

    @ParameterizedTest(name = "CA-02 · {0} interpellato non annulla un'altra pratica della richiedente")
    @EnumSource(TipoErogatore.class)
    void altrePraticheDellaRichiedenteNonAnnullabili(TipoErogatore tipo) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(tipo);
        scenario.richiestaConContatto(titolare, interpellato);
        UUID altra = scenario.richiestaCreata(titolare);

        assertNegatoSenzaModifiche(altra,
                () -> richieste.annullaRichiesta(interpellato.identita(), altra, "Motivo di prova"));
    }

    @ParameterizedTest(name = "CA-02 · un account non interpellato ({0}) non consulta né risponde")
    @EnumSource(TipoErogatore.class)
    void accountNonInterpellatoNonConsultaNeRisponde(TipoErogatore tipo) {
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(TipoErogatore.OPT);
        Account estraneo = tipo == TipoErogatore.OPT ? scenario.opt(ScenarioAccessi.COMUNE_LIMITROFO)
                : scenario.operatore(tipo);
        ContattoDisponibilita contatto = scenario.richiestaConContatto(titolare, interpellato);

        assertNegato(() -> scenario.contatti().consultaContatto(estraneo, contatto.id()));
        assertNegatoSenzaModifiche(contatto.richiestaId(),
                () -> scenario.contatti().rispondiDisponibilita(estraneo, contatto.id(), true));
        assertThat(esitoPerIlBanco(contatto)).isEqualTo(EsitoContatto.IN_ATTESA);
    }

    @ParameterizedTest(name = "CA-02 · {0} interpellato non consulta né risponde al contatto di un altro candidato")
    @EnumSource(TipoErogatore.class)
    void interpellatoNonUsaIlContattoDiUnAltroCandidato(TipoErogatore tipo) {
        Account titolare = scenario.optRichiedente();
        Account candidatoA = scenario.erogatore(tipo);
        Account candidatoB = scenario.erogatore(tipo);
        UUID id = scenario.richiestaPresaInCarico(titolare);

        // #49: un contatto per volta. A risponde prima che il Banco interpelli B.
        ContattoDisponibilita contattoA = scenario.interpella(id, candidatoA);
        scenario.contatti().rispondiDisponibilita(candidatoA, contattoA.id(), false);
        assertThat(esitoPerIlBanco(contattoA)).as("risposta legittima di A").isEqualTo(EsitoContatto.NON_DISPONIBILE);
        ContattoDisponibilita contattoB = scenario.interpella(id, candidatoB);

        // stessa richiesta, ma il contatto ricevuto da A non autorizza il contatto di B
        assertNegato(() -> scenario.contatti().consultaContatto(candidatoA, contattoB.id()));
        assertNegatoSenzaModifiche(id,
                () -> scenario.contatti().rispondiDisponibilita(candidatoA, contattoB.id(), true));
        assertThat(esitoPerIlBanco(contattoB))
                .as("il diniego non modifica il contatto di B").isEqualTo(EsitoContatto.IN_ATTESA);

        // controllo positivo: B risponde al proprio contatto
        scenario.contatti().rispondiDisponibilita(candidatoB, contattoB.id(), true);
        assertThat(esitoPerIlBanco(contattoB)).as("risposta legittima di B").isEqualTo(EsitoContatto.DISPONIBILE);
    }

    @Test
    @DisplayName("CA-02 · la OPT richiedente e il Banco non rispondono al posto dell'interpellato")
    void soloIlDestinatarioRisponde() {
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(TipoErogatore.OPT);
        ContattoDisponibilita contatto = scenario.richiestaConContatto(titolare, interpellato);

        assertNegatoSenzaModifiche(contatto.richiestaId(),
                () -> scenario.contatti().rispondiDisponibilita(titolare, contatto.id(), true));
        assertNegatoSenzaModifiche(contatto.richiestaId(),
                () -> scenario.contatti().rispondiDisponibilita(scenario.banco(), contatto.id(), true));
        assertThat(esitoPerIlBanco(contatto)).isEqualTo(EsitoContatto.IN_ATTESA);
    }

    private EsitoContatto esitoPerIlBanco(ContattoDisponibilita contatto) {
        return scenario.esitoPerIlBanco(contatto.richiestaId(), contatto.id());
    }
}
