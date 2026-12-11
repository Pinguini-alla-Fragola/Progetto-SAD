package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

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
@DisplayName("#24 · Controllo del CSV delle OPT prima dell'importazione")
class ImportazioneOptVerificaTest extends ImportazioneOptBlackBox {

    private static final String VERIFICA = IMPORTAZIONI + "/verifica";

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
