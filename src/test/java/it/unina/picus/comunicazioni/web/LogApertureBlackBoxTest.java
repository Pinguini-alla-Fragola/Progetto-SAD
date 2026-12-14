package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/*
G3 della #324 (US-262): i log di un invio misurato e dei caricamenti dell'immagine, con un codice valido e con uno
inventato, non contengono il codice, gli indirizzi email, gli identificativi degli account, l'IP o il programma di
chi carica. Le richieste portano User-Agent, X-Forwarded-For e indirizzo remoto sintetici e riconoscibili; si
esamina solo l'uscita prodotta dall'invio in poi, così gli accessi di preparazione non contano.
*/
@Tag("US-262")
@DisplayName("US-262 · G3 · I log della misurazione non contengono codici né dati di chi riceve o carica")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ApertureEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
@ExtendWith(OutputCaptureExtension.class)
class LogApertureBlackBoxTest extends BlackBoxPostgresTest {

    private static final String PROGRAMMA = "ProgrammaPostaSintetico-US262/7.3 (collaudo-g3-ua)";
    private static final String IP_INOLTRATO = "198.51.100.62";
    private static final String IP_REMOTO = "192.0.2.62";

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ApertureEmailHttp aperture;

    @BeforeEach
    void prepara() {
        aperture = new ApertureEmailHttp(web, scenario, posta, orologio);
    }

    @AfterEach
    void ripristina() {
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("G3 · Invio misurato e caricamenti con codice valido e inventato: nei log nessun codice, email, id"
            + " di account, IP o user agent")
    void logSenzaDatiIndividuali(CapturedOutput uscita) throws Exception {
        Account banco = scenario.banco();
        LocalDate mese = aperture.riservaMese();
        List<Account> gruppo = aperture.misurabili(ApertureEmailHttp.SOGLIA);
        assertThat(aperture.misurazioneAttiva(banco)).isTrue(); // l'accesso del Banco precede i log esaminati
        int inizio = uscita.getAll().length();

        aperture.invia(banco, gruppo, "COMUNICAZIONE");
        aperture.attendiEmail(gruppo, 1);
        String codice = aperture.codiceComune(gruppo, 1);
        String inventato = ApertureEmailHttp.codiceInventato();
        for (String c : List.of(codice, codice, inventato, "corto", inventato + "x")) {
            aperture.pixel(sintetica(get(ApertureEmailHttp.PIXEL, c)));
        }
        assertThat(aperture.gruppoPresente(banco, mese, "COMUNICAZIONE")).as("controllo positivo: i caricamenti validi sono contati")
                .containsEntry("aperture", 2);

        String log = uscita.getAll().substring(inizio);
        List<String> vietati = new ArrayList<>(List.of(codice, inventato, IP_INOLTRATO, IP_REMOTO, PROGRAMMA,
                "collaudo-g3-ua", banco.email(), banco.id().toString()));
        for (Account destinatario : gruppo) {
            vietati.add(destinatario.email());
            vietati.add(destinatario.id().toString());
        }
        for (String valore : vietati) {
            assertThat(log).as("i log non devono contenere «%s»", valore).doesNotContain(valore);
        }
    }

    /** Richiesta del programma di posta, senza sessione, con intestazioni e indirizzo sintetici. */
    private static MockHttpServletRequestBuilder sintetica(MockHttpServletRequestBuilder richiesta) {
        return richiesta.header("User-Agent", PROGRAMMA).header("X-Forwarded-For", IP_INOLTRATO)
                .with(r -> {
                    r.setRemoteAddr(IP_REMOTO);
                    return r;
                });
    }
}
