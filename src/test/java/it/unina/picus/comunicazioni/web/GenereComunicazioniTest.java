package it.unina.picus.comunicazioni.web;

import static it.unina.picus.comunicazioni.web.ComunicazioniHttp.campi;
import static it.unina.picus.comunicazioni.web.ComunicazioniHttp.inviata;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.comunicazioni.web.ComunicazioniHttp.Pagina;
import it.unina.picus.shared.ComunicazioniBlackBoxTest;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Il Banco consulta separatamente le comunicazioni scritte liberamente e i promemoria. Ogni elenco ha le proprie
 * pagine e il proprio totale; senza filtro l'elenco li contiene entrambi.
 */
@DisplayName("#55 · Comunicazioni e promemoria inviati in elenchi separati")
class GenereComunicazioniTest extends ComunicazioniBlackBoxTest {

    private ComunicazioniHttp comunicazioni;
    private Account banco;

    @BeforeEach
    void preparaClient() {
        comunicazioni = new ComunicazioniHttp(http);
        banco = scenario.banco();
        scenario.optRichiedente();
        scenario.operatore(TipoErogatore.INTERNO_BANCO);
    }

    @Test
    @DisplayName("ogni comunicazione compare in un solo elenco e i totali si completano")
    void elenchiSeparati() throws Exception {
        Pagina comunicazioniPrima = comunicazioni.inviatePerGenere(banco, "comunicazioni");
        Pagina promemoriaPrima = comunicazioni.inviatePerGenere(banco, "promemoria");

        UUID libera = invia("Promemoria per la riunione", "TUTTE_LE_OPT", null);
        UUID senzaOggetto = invia(null, "TUTTE_LE_OPT", "COMUNICAZIONE");
        // Stesso inizio dell'oggetto dai due moduli: conta il genere registrato, non il testo dell'oggetto.
        UUID liberaConPrefisso = invia("Promemoria scheda trimestrale del nuovo portale", "TUTTE_LE_OPT", null);
        UUID schede = invia("Promemoria scheda trimestrale – 3º trimestre 2026", "TUTTI_GLI_OPERATORI", "PROMEMORIA");
        UUID conteggi = invia("Promemoria conteggi trimestrali – 3º trimestre 2026", "TUTTE_LE_OPT", "PROMEMORIA");

        Pagina soloComunicazioni = comunicazioni.inviatePerGenere(banco, "comunicazioni");
        Pagina soloPromemoria = comunicazioni.inviatePerGenere(banco, "promemoria");
        Pagina tutte = comunicazioni.inviate(banco);

        for (UUID id : List.of(libera, senzaOggetto, liberaConPrefisso)) {
            assertThat(soloComunicazioni.contiene(id)).isTrue();
            assertThat(soloPromemoria.contiene(id)).isFalse();
            assertThat(tutte.contiene(id)).isTrue();
        }
        for (UUID id : List.of(schede, conteggi)) {
            assertThat(soloPromemoria.contiene(id)).isTrue();
            assertThat(soloComunicazioni.contiene(id)).isFalse();
            assertThat(tutte.contiene(id)).isTrue();
        }
        assertThat(soloComunicazioni.totale()).isEqualTo(comunicazioniPrima.totale() + 3);
        assertThat(soloPromemoria.totale()).isEqualTo(promemoriaPrima.totale() + 2);
        assertThat(soloComunicazioni.totale() + soloPromemoria.totale()).isEqualTo(tutte.totale());
    }

    @Test
    @DisplayName("un genere sconosciuto riceve 400, uno vuoto vale come nessun filtro")
    void genereNonValido() throws Exception {
        assertThat(comunicazioni.statoInviatePerGenere(banco, "altro")).isEqualTo(400);
        assertThat(comunicazioni.inviatePerGenere(banco, "").totale()).isEqualTo(comunicazioni.inviate(banco).totale());
    }

    @Test
    @DisplayName("un genere di invio sconosciuto riceve 400 sul campo genere e non registra nulla")
    void genereDiInvioNonValido() throws Exception {
        Pagina prima = comunicazioni.inviate(banco);
        Map<String, Object> campi = campi("Oggetto", "Testo sintetico " + marcatore(), "TUTTE_LE_OPT", null);
        campi.put("genere", "AVVISO");

        var risposta = comunicazioni.inviaJson(banco, campi);

        assertThat(risposta.getStatus()).isEqualTo(400);
        assertThat(risposta.getContentAsString()).contains("genere");
        assertThat(comunicazioni.inviate(banco).totale()).isEqualTo(prima.totale());
    }

    private UUID invia(String titolo, String destinatari, String genere) throws Exception {
        Map<String, Object> campi = campi(titolo, "Testo sintetico " + marcatore(), destinatari, null);
        if (genere != null) {
            campi.put("genere", genere);
        }
        return inviata(comunicazioni.inviaJson(banco, campi)).id();
    }
}
