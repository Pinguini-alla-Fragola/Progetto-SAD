package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
C1 della #324 (US-262, contratto della #680): il link si legge dall'attributo href del pulsante nella parte HTML
dell'email consegnata alla posta di prova. Ogni destinatario ha il suo codice; lo stesso destinatario ritrova il suo
codice nel sollecito, anche quando il sollecito arriva al secondo tentativo dopo un rifiuto della posta.
*/
@Tag("US-262")
@DisplayName("US-262 · C1 · Il pulsante dell'email porta un codice per destinatario, stabile nei ritenti e nei solleciti")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ClicEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class LinkPulsanteEmailBlackBoxTest extends BlackBoxPostgresTest {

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
    @DisplayName("C1 · href del pulsante: codice diverso per due destinatari, uguale nel sollecito e nel suo ritento"
            + " dopo un guasto di consegna")
    void codicePerDestinatario() throws Exception {
        Account banco = scenario.banco();
        List<Account> gruppo = clic.opt(2);
        Account primo = gruppo.get(0);
        Account secondo = gruppo.get(1);
        UUID id = clic.invia(banco, ClicEmailHttp.titolo("C1"), gruppo);
        clic.attendiEmail(gruppo, 1);

        String codicePrimo = clic.codice(primo, id, 1);
        String codiceSecondo = clic.codice(secondo, id, 1);
        assertThat(codicePrimo).as("codici di due destinatari").isNotEqualTo(codiceSecondo);

        // Sollecito: il primo destinatario è rifiutato dalla posta al primo tentativo.
        posta.guastoPer(primo.email());
        assertThat(clic.sollecita(banco, id)).isEqualTo(2);
        clic.attendiEmail(List.of(secondo), 2);
        assertThat(posta.rifiutatePer(primo.email())).as("tentativo rifiutato").isPositive();
        assertThat(clic.ricevute(primo)).hasSize(1);
        assertThat(clic.codice(secondo, id, 2)).as("codice nel sollecito").isEqualTo(codiceSecondo);

        // Ritento dopo il guasto: la posta torna disponibile e l'orologio supera l'attesa fra i tentativi.
        posta.ripristinaPer(primo.email());
        clic.avanza(Duration.ofMinutes(5));
        clic.attendiEmail(List.of(primo), 2);
        assertThat(clic.codice(primo, id, 2)).as("codice nel ritento del sollecito").isEqualTo(codicePrimo);
    }
}
