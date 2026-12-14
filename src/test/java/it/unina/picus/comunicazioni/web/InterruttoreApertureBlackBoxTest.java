package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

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
G4 della #324 (US-262): transizioni dell'interruttore del Banco, cambiato solo con PUT e versioneRecord. Spento, un
invio ad almeno 10 destinatari misurabili parte senza immagine. Spento e riacceso dopo una campagna con immagine, il
vecchio codice non conta più nel riepilogo e una campagna nuova riceve un codice diverso. In @AfterEach l'interruttore
torna acceso, com'è all'avvio.
*/
@Tag("US-262")
@DisplayName("US-262 · G4 · Interruttore della misurazione: spento, spento e riacceso")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ApertureEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class InterruttoreApertureBlackBoxTest extends BlackBoxPostgresTest {

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ApertureEmailHttp aperture;
    private Account banco;

    @BeforeEach
    void prepara() throws Exception {
        aperture = new ApertureEmailHttp(web, scenario, posta, orologio);
        banco = scenario.banco();
        assertThat(aperture.misurazioneAttiva(banco)).as("la prova parte con la misurazione accesa").isTrue();
    }

    @AfterEach
    void ripristina() throws Exception {
        if (!aperture.misurazioneAttiva(banco)) {
            aperture.interruttore(banco, true);
        }
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("G4 · Interruttore spento con PUT e versioneRecord: un invio a 11 destinatari misurabili parte"
            + " senza immagine e il mese non ha gruppi")
    void spentoNessunaImmagine() throws Exception {
        LocalDate mese = aperture.riservaMese();
        aperture.interruttore(banco, false);
        List<Account> gruppo = aperture.misurabili(ApertureEmailHttp.SOGLIA + 1);

        aperture.invia(banco, gruppo, "COMUNICAZIONE");
        aperture.attendiEmail(gruppo, 1);

        for (Account destinatario : gruppo) {
            assertThat(aperture.ricevute(destinatario)).as("email di " + destinatario.email()).singleElement()
                    .satisfies(email -> assertThat(ApertureEmailHttp.senzaMisurazione(email)).isTrue());
        }
        assertThat(ApertureEmailHttp.gruppo(aperture.riepilogo(banco), mese, "COMUNICAZIONE"))
                .as("nessun invio misurato nel mese").isEmpty();
    }

    @Test
    @DisplayName("G4 · Campagna con immagine, poi spento e riacceso: il vecchio codice non aumenta più le aperture,"
            + " una campagna nuova riceve un codice diverso")
    void spentoERiacceso() throws Exception {
        LocalDate mese = aperture.riservaMese();
        List<Account> primi = aperture.misurabili(ApertureEmailHttp.SOGLIA);
        aperture.invia(banco, primi, "COMUNICAZIONE");
        aperture.attendiEmail(primi, 1);
        String vecchio = aperture.codiceComune(primi, 1);
        aperture.pixel(vecchio);
        assertThat(aperture.gruppoPresente(banco, mese, "COMUNICAZIONE")).as("controllo positivo prima dello spegnimento")
                .containsEntry("invii", 10).containsEntry("aperture", 1);

        aperture.interruttore(banco, false);
        aperture.interruttore(banco, true);
        Map<String, Object> riacceso = aperture.gruppoPresente(banco, mese, "COMUNICAZIONE");
        for (int i = 0; i < 3; i++) {
            aperture.pixel(vecchio);
        }
        assertThat(aperture.gruppoPresente(banco, mese, "COMUNICAZIONE"))
                .as("il vecchio codice, dopo spegnimento e riaccensione, non conta").isEqualTo(riacceso)
                .containsEntry("aperture", 1);

        List<Account> nuovi = aperture.misurabili(ApertureEmailHttp.SOGLIA);
        aperture.invia(banco, nuovi, "COMUNICAZIONE");
        aperture.attendiEmail(nuovi, 1);
        String nuovo = aperture.codiceComune(nuovi, 1);
        assertThat(nuovo).as("codice della campagna nuova").isNotEqualTo(vecchio);
        aperture.pixel(nuovo);
        aperture.pixel(vecchio);
        assertThat(aperture.gruppoPresente(banco, mese, "COMUNICAZIONE")).as("conta solo il codice nuovo")
                .containsEntry("invii", 20).containsEntry("aperture", 2);
    }
}
