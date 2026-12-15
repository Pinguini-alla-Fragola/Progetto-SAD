package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
C6 della #324 (US-262, contratto della #680): i log dell'invio, della consegna e dei clic (valido, ripetuto, con un
altro account, con un codice non valido) non contengono il codice del pulsante né l'email dei destinatari; si esamina
solo l'uscita prodotta dall'invio in poi, dopo gli accessi. La privacy policy è in PrivacyClicBlackBoxTest.
*/
@Tag("US-262")
@DisplayName("US-262 · C6 · I log di invio e clic non contengono codici né email")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ClicEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
@ExtendWith(OutputCaptureExtension.class)
class LogClicBlackBoxTest extends BlackBoxPostgresTest {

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
    @DisplayName("C6 · Invio, consegna e clic: nei log nessun codice del pulsante né email dei destinatari")
    void logSenzaCodiciNeEmail(CapturedOutput uscita) throws Exception {
        Account banco = scenario.banco();
        List<Account> gruppo = clic.opt(3);
        for (Account account : gruppo) {
            clic.come(account, get("/api/comunicazioni/da-confermare").accept(MediaType.APPLICATION_JSON));
        }
        clic.letturaAllApertura(banco); // accesso del Banco prima dei log esaminati
        int inizio = uscita.getAll().length();

        String titolo = ClicEmailHttp.titolo("C6");
        UUID id = clic.invia(banco, titolo, gruppo);
        clic.attendiEmail(gruppo, 1);
        List<String> codici = new ArrayList<>();
        for (Account account : gruppo) {
            codici.add(clic.codice(account, id, 1));
        }
        clic.clic(gruppo.get(0), id, codici.get(0));
        clic.clic(gruppo.get(0), id, codici.get(0));
        clic.clic(gruppo.get(1), id, codici.get(0));
        clic.clic(gruppo.get(2), id, "f".repeat(64));
        assertThat(clic.riga(banco, titolo, id)).as("controllo positivo: il clic valido è contato")
                .containsEntry("emailAperte", 1);

        String log = uscita.getAll().substring(inizio);
        List<String> vietati = new ArrayList<>(codici);
        vietati.add("f".repeat(64));
        gruppo.forEach(account -> vietati.add(account.email()));
        for (String valore : vietati) {
            assertThat(log).as("i log non devono contenere «%s»", valore).doesNotContain(valore);
        }
    }
}
