package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ComandiSimultanei;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
C2 della #324 (US-262, contratto della #680): il clic conta una volta, solo per il destinatario a cui appartiene il
codice e solo dopo il suo accesso. Senza sessione (come un filtro antispam che controlla i link), con un altro
account, come Banco o con un codice non valido non conta. Dopo il clic si torna all'indirizzo senza codice. I numeri
si leggono dal riepilogo, filtrato con la parola univoca del titolo.
*/
@Tag("US-262")
@Tag("task-324")
@DisplayName("US-262 · C2 · Il clic sul pulsante conta una volta e solo per il destinatario in sessione")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ClicEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class ClicEmailBlackBoxTest extends BlackBoxPostgresTest {

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ClicEmailHttp clic;

    @BeforeEach
    void prepara() {
        clic = new ClicEmailHttp(web, scenario, posta, orologio);
    }

    @AfterEach
    void ripristina() {
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("C2 · Due sessioni dello stesso destinatario aprono insieme il pulsante, il clic conta una sola volta")
    void clicDaDueSessioni() throws Exception {
        Account banco = scenario.banco();
        Account destinatario = scenario.optRichiedente();
        String titolo = ClicEmailHttp.titolo("C2");
        UUID id = clic.invia(banco, titolo, List.of(destinatario));
        clic.attendiEmail(List.of(destinatario), 1);
        String codice = clic.codice(destinatario, id, 1);
        var prima = clic.http().accedi(destinatario);
        var seconda = clic.http().accedi(destinatario);

        var risposte = ComandiSimultanei.esegui(() -> apri(prima, id, codice), () -> apri(seconda, id, codice));

        assertThat(risposte).as("entrambi i ritorni alla comunicazione")
                .allSatisfy(risposta -> ClicEmailHttp.assertRitornoSenzaCodice(risposta, id));
        assertThat(clic.riga(banco, titolo, id)).as("un'apertura email, nessuna conferma di lettura")
                .containsEntry("emailConsegnate", 1).containsEntry("emailAperte", 1).containsEntry("confermate", 0);
    }

    private MockHttpServletResponse apri(MockHttpSession sessione, UUID id, String codice) throws Exception {
        return clic.http().esegui(get("/comunicazioni/{id}", id).session(sessione)
                .param("da-email", codice).accept(MediaType.TEXT_HTML));
    }

    @Test
    @DisplayName("C2 · Senza sessione chiede l'accesso; altro account, Banco e codice non valido non contano; il clic"
            + " del destinatario conta 1 con redirect senza codice; il secondo non cambia nulla")
    void soloIlDestinatario() throws Exception {
        Account banco = scenario.banco();
        List<Account> gruppo = clic.opt(2);
        Account destinatario = gruppo.get(0);
        Account altro = gruppo.get(1);
        String titolo = ClicEmailHttp.titolo("C2");
        UUID id = clic.invia(banco, titolo, gruppo);
        clic.attendiEmail(gruppo, 1);
        String codice = clic.codice(destinatario, id, 1);
        Map<String, Object> iniziale = clic.riga(banco, titolo, id);
        assertThat(iniziale).containsEntry("emailConsegnate", 2).containsEntry("emailAperte", 0);

        // Link aperto senza sessione: chiede l'accesso.
        MockHttpServletResponse anonimo = clic.http().esegui(get("/comunicazioni/{id}", id).param("da-email", codice)
                .accept(MediaType.TEXT_HTML));
        assertThat(anonimo.getStatus()).as("senza sessione").isEqualTo(302);
        assertThat(anonimo.getRedirectedUrl()).as("verso l'accesso").endsWith("/login");

        // Altro destinatario, Banco e codice non valido.
        ClicEmailHttp.assertRitornoSenzaCodice(clic.clic(altro, id, codice), id);
        ClicEmailHttp.assertRitornoSenzaCodice(clic.clic(banco, id, codice), id);
        ClicEmailHttp.assertRitornoSenzaCodice(clic.clic(destinatario, id, "non-un-codice"), id);
        ClicEmailHttp.assertRitornoSenzaCodice(clic.clic(destinatario, id, codice.replace(codice.charAt(0),
                codice.charAt(0) == 'a' ? 'b' : 'a')), id);
        assertThat(clic.riga(banco, titolo, id)).as("nessun clic valido finora").isEqualTo(iniziale);

        // Il destinatario, dopo l'accesso.
        ClicEmailHttp.assertRitornoSenzaCodice(clic.clic(destinatario, id, codice), id);
        Map<String, Object> dopo = clic.riga(banco, titolo, id);
        assertThat(dopo).containsEntry("emailAperte", 1).containsEntry("emailConsegnate", 2)
                .containsEntry("confermate", 0);

        ClicEmailHttp.assertRitornoSenzaCodice(clic.clic(destinatario, id, codice), id);
        clic.clic(altro, id, codice);
        assertThat(clic.riga(banco, titolo, id)).as("secondo clic e clic altrui dopo il primo").isEqualTo(dopo);
    }
}
