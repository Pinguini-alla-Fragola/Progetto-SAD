package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Controllo del file prima dell'importazione ({@code POST /api/opt/importazioni/verifica}): prevede l'esito di ogni
 * riga come l'importazione, ma non registra account né profili, non mette inviti in coda e non scrive nel registro
 * delle operazioni. Come l'importazione è riservato al Banco.
 */
@Tag("task-672")
@DisplayName("#24 · Controllo del CSV delle OPT prima dell'importazione")
class ImportazioneOptVerificaTest extends ImportazioneOptBlackBox {

    private static final String VERIFICA = IMPORTAZIONI + "/verifica";
    private static final String ESPORTA = "/api/opt/anagrafica.csv";
    private static final int UN_MIB = 1024 * 1024;

    @Test
    @DisplayName("#669 · Il confronto accetta esattamente 1 MiB, contando i byte UTF-8")
    void alLimiteDelControllo() throws Exception {
        var sessione = http.accedi(scenario.banco());
        // Il nome viene ripulito dagli spazi di coda, la lettera accentata occupa due byte.
        String base = csv(nuovaRiga().conNome("Città"));
        int spazi = UN_MIB - base.getBytes(StandardCharsets.UTF_8).length;
        byte[] file = base.replace("Città", "Città" + " ".repeat(spazi)).getBytes(StandardCharsets.UTF_8);

        var risposta = esegui(caricamento(VERIFICA, sessione, http.csrf(sessione), file));

        assertThat(risposta.getStatus()).as("file al limite").isEqualTo(200);
        assertEsito("CREATA", report(risposta), 2);
    }

    @Test
    @DisplayName("#669 · Un file sostitutivo di 1 MiB più un byte invalida anche il precedente avviso di rimozione")
    void sostituzioneOltreIlLimite() throws Exception {
        Account opt = optRegistrata();
        salvaSede(opt, "Via Roma 1");
        Riga trasferimento = rigaDi(opt).conComune("portici");
        var sessione = http.accedi(scenario.banco());
        String precedente = verifica(sessione, trasferimento);
        assertThat(JsonPath.<Boolean>read(precedente, "$.confronti['2'].rimuoveSede")).as("primo avviso").isTrue();

        var risposta = esegui(caricamento(VERIFICA, sessione, http.csrf(sessione), new byte[UN_MIB + 1]));

        assertThat(risposta.getStatus()).as("un byte oltre il limite").isEqualTo(413);
        assertScartata(report(conferma(sessione, trasferimento)), 2);
        assertSede(opt, "Via Roma 1", 40.85, 14.26);
    }

    @Test
    @DisplayName("#669 · Confronto riservato all'anteprima, sede rimossa solo al cambio di comune, email invariata")
    void confronto() throws Exception {
        Account opt = optRegistrata();
        Riga originale = rigaDi(opt);
        salvaSede(opt, "Via Prova 1");
        var sessione = http.accedi(scenario.banco());
        String altra = nuovaRiga().email();
        Riga proposta = originale.conNome("  Ente modificato  ").conComune("063059").conEmail(altra);
        String bozza = verifica(sessione, proposta);
        assertThat(JsonPath.<String>read(bozza, "$.confronti['2'].nome.attuale")).isEqualTo(originale.nome());
        assertThat(JsonPath.<String>read(bozza, "$.confronti['2'].nome.nelFile")).isEqualTo("Ente modificato");
        assertThat(JsonPath.<String>read(bozza, "$.confronti['2'].comune.attuale")).isEqualTo(COMUNE);
        assertThat(JsonPath.<String>read(bozza, "$.confronti['2'].comune.nelFile")).isEqualTo("portici");
        assertThat(JsonPath.<String>read(bozza, "$.confronti['2'].email.attuale")).isEqualTo(originale.email());
        assertThat(JsonPath.<String>read(bozza, "$.confronti['2'].email.nelFile")).isEqualTo(altra);
        assertThat(JsonPath.<Boolean>read(bozza, "$.confronti['2'].rimuoveSede")).isTrue();
        assertThat(bozza).doesNotContain("Via Prova");
        assertThat(rigaDi(opt)).isEqualTo(originale);
        assertThat(sede(opt)).isEqualTo("Via Prova 1");

        Riga soloNome = proposta.conComune("063049");
        assertThat(JsonPath.<Boolean>read(verifica(sessione, soloNome), "$.confronti['2'].rimuoveSede")).isFalse();
        assertEsito("AGGIORNATA", importa(csv(soloNome)), 2);
        assertThat(sede(opt)).isEqualTo("Via Prova 1");
        assertThat(JsonPath.<String>read(verifica(sessione, soloNome), "$.righe[0].esito")).isEqualTo("INVARIATA");
        assertThat(JsonPath.<Boolean>read(verifica(sessione, proposta), "$.confronti['2'].rimuoveSede")).isTrue();
        var finale = conferma(sessione, proposta);
        assertEsito("AGGIORNATA", report(finale), 2);
        assertThat(finale.getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("confronti", originale.codice(), originale.email(), altra, "Ente modificato", "portici");
        assertThat(sede(opt)).isNull();
        assertThat(rigaDi(opt)).isEqualTo(originale.conNome("Ente modificato").conComune("portici"));
    }

    @Test
    @DisplayName("#669 · Una sede inserita dopo il controllo richiede una nuova anteprima solo per la riga coinvolta")
    void sedeAggiuntaDopoIlControllo() throws Exception {
        Account opt = optRegistrata();
        Account altra = optRegistrata();
        Riga originale = rigaDi(opt);
        Riga spostata = originale.conComune("063059").conNome("Ente trasferito");
        Riga rinominata = rigaDi(altra).conNome("Altro ente");
        var sessione = http.accedi(scenario.banco());
        String prima = verifica(sessione, spostata, rinominata);
        assertThat(JsonPath.<Boolean>read(prima, "$.confronti['2'].rimuoveSede")).isFalse();

        salvaSede(opt, "Via Roma 1");
        var esiti = report(conferma(sessione, spostata, rinominata));
        assertScartata(esiti, 2);
        assertThat(esiti.get(2).motivi()).anyMatch(motivo -> motivo.contains("Ripeti il controllo"));
        assertThat(rigaDi(opt)).isEqualTo(originale);
        assertSede(opt, "Via Roma 1", 40.85, 14.26);
        assertEsito("AGGIORNATA", esiti, 3);
        assertThat(rigaDi(altra)).isEqualTo(rinominata);

        String dopo = verifica(sessione, spostata, rinominata);
        assertThat(JsonPath.<Boolean>read(dopo, "$.confronti['2'].rimuoveSede")).isTrue();
        assertEsito("AGGIORNATA", report(conferma(sessione, spostata, rinominata)), 2);
        assertThat(rigaDi(opt)).isEqualTo(spostata.conComune("portici"));
        assertSede(opt, null, null, null);
    }

    @Test
    @DisplayName("#669 · La sede sostituita dopo l'avviso resta intatta e la conferma non è riutilizzabile")
    void sedeSostituita() throws Exception {
        Account opt = optRegistrata();
        Riga proposta = rigaDi(opt).conComune("portici");
        var sessione = http.accedi(scenario.banco());
        salvaSede(opt, "Via Roma 1");
        verifica(sessione, proposta);
        salvaSede(opt, "Via Roma 2");
        assertScartata(report(conferma(sessione, proposta)), 2);
        assertSede(opt, "Via Roma 2", 40.85, 14.26);
        salvaSede(opt, "Via Roma 1");
        assertScartata(report(conferma(sessione, proposta)), 2);
        verifica(sessione, proposta);
        jdbc.update("update utenze_profili_opt set sede_longitudine = 14.27 where account_id = ?", opt.id());
        assertScartata(report(conferma(sessione, proposta)), 2);
        assertSede(opt, "Via Roma 1", 40.85, 14.27);
    }

    @Test
    @DisplayName("#669 · Il permesso di rimuovere la sede non passa a un'altra sessione o a un CSV diverso")
    void verificaLegataAllaSessioneEAlFile() throws Exception {
        Account opt = optRegistrata();
        Riga proposta = rigaDi(opt).conComune("portici");
        var sessione = http.accedi(scenario.banco());
        var altra = http.accedi(scenario.banco());
        salvaSede(opt, "Via Roma 1");
        verifica(sessione, proposta);
        assertScartata(report(conferma(altra, proposta)), 2);
        assertScartata(report(conferma(sessione, proposta.conNome("Altro nome"))), 2);
        assertSede(opt, "Via Roma 1", 40.85, 14.26);
    }

    @Test
    @DisplayName("#669 · Due schede con lo stesso CSV non possono scambiarsi l'avviso sulla sede")
    void dueSchede() throws Exception {
        Account opt = optRegistrata();
        Riga proposta = rigaDi(opt).conComune("portici");
        var sessione = http.accedi(scenario.banco());
        var prima = UUID.randomUUID();
        var seconda = UUID.randomUUID();
        inviaDaScheda(VERIFICA, sessione, prima, proposta);
        salvaSede(opt, "Via Roma 1");
        inviaDaScheda(VERIFICA, sessione, seconda, proposta);
        assertScartata(report(inviaDaScheda(IMPORTAZIONI, sessione, prima, proposta)), 2);
        assertSede(opt, "Via Roma 1", 40.85, 14.26);
        assertEsito("AGGIORNATA", report(inviaDaScheda(IMPORTAZIONI, sessione, seconda, proposta)), 2);
        assertSede(opt, null, null, null);
    }

    private MockHttpServletResponse inviaDaScheda(String rotta, MockHttpSession sessione, UUID id, Riga riga)
            throws Exception {
        var richiesta = (MockMultipartHttpServletRequestBuilder) caricamento(rotta, sessione, http.csrf(sessione),
                csv(riga).getBytes(StandardCharsets.UTF_8));
        var risposta = esegui(richiesta.header("X-Picus-Controllo-CSV", id.toString()));
        assertThat(risposta.getStatus()).isEqualTo(200);
        return risposta;
    }

    private void salvaSede(Account opt, String indirizzo) {
        jdbc.update("""
                update utenze_profili_opt set sede_indirizzo = ?, sede_latitudine = 40.85,
                    sede_longitudine = 14.26 where account_id = ?
                """, indirizzo, opt.id());
    }

    private void assertSede(Account opt, String indirizzo, Double latitudine, Double longitudine) {
        assertThat(jdbc.queryForMap("""
                select sede_indirizzo, sede_latitudine, sede_longitudine from utenze_profili_opt where account_id = ?
                """, opt.id())).containsEntry("sede_indirizzo", indirizzo)
                .containsEntry("sede_latitudine", latitudine).containsEntry("sede_longitudine", longitudine);
    }

    private MockHttpServletResponse conferma(MockHttpSession sessione, Riga... righe) throws Exception {
        var risposta = esegui(caricamento(sessione, http.csrf(sessione), csv(righe).getBytes(StandardCharsets.UTF_8)));
        assertThat(risposta.getStatus()).isEqualTo(200);
        return risposta;
    }

    private String verifica(MockHttpSession sessione, Riga... righe) throws Exception {
        var risposta = esegui(caricamento(VERIFICA, sessione, http.csrf(sessione), csv(righe).getBytes(StandardCharsets.UTF_8)));
        assertThat(risposta.getStatus()).isEqualTo(200);
        assertThat(risposta.getHeader("Cache-Control")).contains("no-store");
        return risposta.getContentAsString(StandardCharsets.UTF_8);
    }

    private String sede(Account opt) {
        return jdbc.queryForObject("select sede_indirizzo from utenze_profili_opt where account_id = ?", String.class, opt.id());
    }

    @Test
    @DisplayName("#669 · Email occupata, duplicati e revoche non divulgano anagrafiche nel confronto")
    void scartiSenzaConfronto() throws Exception {
        Account revocata = optRegistrata();
        Riga revocataCsv = rigaDi(revocata);
        scenario.revoca(revocata);
        Riga doppia = rigaDi(optRegistrata());
        var occupata = rigaDi(optRegistrata()).conEmail(optRegistrata().email());
        String risposta = verifica(http.accedi(scenario.banco()), occupata, doppia, doppia, revocataCsv);
        assertThat(JsonPath.<List<String>>read(risposta, "$.righe[*].esito")).hasSize(4).containsOnly("SCARTATA");
        assertThat(JsonPath.<Map<String, Object>>read(risposta, "$.confronti")).isEmpty();
        assertThat(risposta).doesNotContain(occupata.email(), doppia.email(), revocataCsv.email());
    }

    @Test
    @DisplayName("#669 · Senza sessione non sono accessibili né CSV né confronto")
    void anonimo() throws Exception {
        var anonima = http.sessioneAnonima();
        ClientHttp.assertNonAutenticatoSenzaDati(esegui(get(ESPORTA)));
        ClientHttp.assertNonAutenticatoSenzaDati(esegui(caricamento(VERIFICA, anonima.sessione(), anonima.csrf(),
                csv(nuovaRiga()).getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    @DisplayName("Il Banco vede l'esito previsto di ogni riga senza scritture; l'importazione dello stesso file dà gli stessi esiti")
    void esitiPrevistiSenzaScritture() throws Exception {
        Account uguale = optRegistrata();
        Account cambiata = optRegistrata();
        Riga nuova = nuovaRiga();
        String file = csv(nuova, rigaDi(uguale), rigaDi(cambiata).conNome("Nome da aggiornare"),
                nuovaRiga().conComune(""));
        MockHttpSession sessione = http.accedi(scenario.banco());
        Istantanea prima = istantanea();
        Map<String, Integer> invii = invii(List.of(nuova.email(), uguale.email(), cambiata.email()));
        long voci = vociRegistro(scenario.banco());

        MockHttpServletResponse risposta = esegui(caricamento(VERIFICA, sessione, http.csrf(sessione),
                file.getBytes(StandardCharsets.UTF_8)));

        assertThat(risposta.getStatus()).isEqualTo(200);
        Map<Integer, EsitoRiga> previsti = report(risposta);
        assertEsito("CREATA", previsti, 2);
        assertEsito("INVARIATA", previsti, 3);
        assertEsito("AGGIORNATA", previsti, 4);
        assertScartata(previsti, 5);
        assertThat(istantanea()).as("il controllo non crea né modifica account").isEqualTo(prima);
        assertThat(vociRegistro(scenario.banco())).as("il controllo non entra nel registro delle operazioni").isEqualTo(voci);
        assertInviiInvariati(invii);

        Map<Integer, EsitoRiga> importati = importa(file);
        assertThat(esiti(importati)).as("l'importazione conferma gli esiti previsti").isEqualTo(esiti(previsti));
        assertThat(importati.get(5).motivi()).as("stessi motivi per la riga scartata").isEqualTo(previsti.get(5).motivi());
        attendiUnInvito(nuova);
    }

    @Test
    @DisplayName("File illeggibile: 400 con il motivo, come per l'importazione, e nessuna scrittura")
    void fileNonValido() throws Exception {
        MockHttpSession sessione = http.accedi(scenario.banco());
        Istantanea prima = istantanea();

        MockHttpServletResponse risposta = esegui(caricamento(VERIFICA, sessione, http.csrf(sessione),
                "colonna\nvalore\n".getBytes(StandardCharsets.UTF_8)));

        assertThat(risposta.getStatus()).isEqualTo(400);
        String messaggio = JsonPath.read(risposta.getContentAsString(StandardCharsets.UTF_8), "$.messaggio");
        assertThat(messaggio).as("il motivo del rifiuto va mostrato sul campo del file").isNotBlank();
        assertThat(istantanea()).isEqualTo(prima);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = RuoloUtente.class, names = { "OPT", "OPERATORE" })
    @DisplayName("OPT e Operatore ricevono 403 senza corpo: il controllo non rivela gli account esistenti")
    void soloIlBanco(RuoloUtente ruolo) throws Exception {
        Account attore = ruolo == RuoloUtente.OPT ? optRegistrata() : scenario.operatore(TipoErogatore.INTERNO_BANCO);
        Account registrata = optRegistrata();
        MockHttpSession sessione = http.accedi(attore);

        MockHttpServletResponse risposta = esegui(caricamento(VERIFICA, sessione, http.csrf(sessione),
                csv(rigaDi(registrata), nuovaRiga()).getBytes(StandardCharsets.UTF_8)));

        ClientHttp.assertDiniegoSenzaCorpo(risposta);
        ClientHttp.assertDiniegoSenzaCorpo(esegui(get(ESPORTA).session(sessione)));
    }

    /** Esito per numero di riga: l'importazione aggiunge alle righe create la nota dell'invito accodato. */
    private static Map<Integer, String> esiti(Map<Integer, EsitoRiga> report) {
        return report.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, riga -> riga.getValue().esito()));
    }

    private long vociRegistro(Account banco) {
        return jdbc.queryForObject("select count(*) from registro_operazioni where account_id = ?", Long.class,
                banco.id());
    }
}
