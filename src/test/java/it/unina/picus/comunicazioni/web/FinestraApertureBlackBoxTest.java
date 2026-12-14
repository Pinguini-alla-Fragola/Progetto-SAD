package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
G7 della #324 (US-262), con l'orologio della suite. Il primo tentativo, alle 22:50 UTC del 31 dicembre (23:50 a Roma,
ancora dicembre), è rifiutato dalla posta di prova per tutti; il primo invio riuscito arriva alle 23:30 UTC (00:30 del
1° gennaio a Roma) e il mese è gennaio. Un destinatario resta guasto e viene rifiutato di nuovo un'ora dopo l'ultimo
invio riuscito: né il mese né la scadenza si spostano. Un caricamento appena prima delle 168 ore dall'ultimo invio
riuscito conta; uno a 168 ore no, risponde comunque 200 con la GIF e non cambia nulla.

Gli istanti sono limitati dall'orologio letto prima e dopo la consegna: l'ultimo invio riuscito cade fra i due, quindi
"appena prima" è 60 s prima delle 168 ore dal limite inferiore e "a 168 ore" è il limite superiore più 168 ore.
*/
@Tag("US-262")
@DisplayName("US-262 · G7 · Mese di Roma e finestra di 168 ore dall'ultimo invio riuscito")
@Import({PostaDiProvaAvvisi.Configurazione.class, OrologioDiProva.Configurazione.class})
@TestPropertySource(properties = ApertureEmailHttp.POSTA_US262)
@Execution(ExecutionMode.SAME_THREAD)
class FinestraApertureBlackBoxTest extends BlackBoxPostgresTest {

    private static final String GENERE = "COMUNICAZIONE";

    @Autowired
    private WebApplicationContext web;

    @Autowired
    private PostaDiProvaAvvisi posta;

    @Autowired
    private OrologioDiProva orologio;

    private ApertureEmailHttp aperture;
    private Account banco;

    @BeforeEach
    void prepara() {
        aperture = new ApertureEmailHttp(web, scenario, posta, orologio);
        banco = scenario.banco();
    }

    @AfterEach
    void ripristina() {
        posta.ripristinaTutti();
    }

    @Test
    @DisplayName("G7 · Primo invio riuscito alle 23:30 UTC del 31/12 → gennaio; rifiuti SMTP che non spostano mese né"
            + " scadenza; caricamento a 168 h escluso, appena prima incluso; codice scaduto: 200, GIF, nulla cambia")
    void meseEFinestra() throws Exception {
        // Il dicembre dell'anno del primo mese libero non è prima di quel mese: né lui né il gennaio dopo sono usati.
        int anno = aperture.primoMeseLibero().getYear();
        Instant rifiuto = LocalDateTime.of(anno, 12, 31, 22, 50).toInstant(ZoneOffset.UTC);
        Instant primoRiuscito = LocalDateTime.of(anno, 12, 31, 23, 30).toInstant(ZoneOffset.UTC);
        LocalDate dicembre = LocalDate.of(anno, 12, 1);
        LocalDate gennaio = LocalDate.of(anno + 1, 1, 1);

        List<Account> gruppo = aperture.misurabili(ApertureEmailHttp.SOGLIA + 1);
        Account guasto = gruppo.getLast();
        List<Account> riusciti = gruppo.subList(0, ApertureEmailHttp.SOGLIA);
        gruppo.forEach(account -> posta.guastoPer(account.email()));

        // Primo tentativo ancora a dicembre (ora di Roma): rifiutato per tutti.
        aperture.portaA(rifiuto);
        aperture.invia(banco, gruppo, GENERE);
        aperture.giro();
        assertThat(gruppo).allSatisfy(a -> assertThat(posta.rifiutatePer(a.email())).isPositive());
        assertThat(gruppo).allSatisfy(a -> assertThat(aperture.ricevute(a)).isEmpty());
        assertThat(ApertureEmailHttp.gruppo(aperture.riepilogo(banco), dicembre, GENERE))
                .as("i rifiuti non fissano il mese").isEmpty();

        // Primo invio riuscito alle 23:30 UTC: 00:30 del 1° gennaio a Roma.
        riusciti.forEach(account -> posta.ripristinaPer(account.email()));
        aperture.portaA(primoRiuscito);
        Instant inizio = aperture.ora();
        aperture.attendiEmail(riusciti, 1);
        Instant fine = aperture.ora();
        String codice = aperture.codiceComune(riusciti, 1);
        int rifiutiPrima = posta.rifiutatePer(guasto.email());

        // Un nuovo rifiuto, dopo l'ultimo invio riuscito: non deve allungare la finestra.
        aperture.avanza(Duration.ofHours(1));
        aperture.giro();
        assertThat(posta.rifiutatePer(guasto.email())).as("nuovo tentativo rifiutato").isGreaterThan(rifiutiPrima);

        Map<String, Object> riepilogo = aperture.riepilogo(banco);
        assertThat(ApertureEmailHttp.gruppo(riepilogo, dicembre, GENERE)).as("niente a dicembre").isEmpty();
        assertThat(ApertureEmailHttp.gruppo(riepilogo, gennaio, GENERE)).as("il mese è gennaio, ora di Roma").get()
                .satisfies(g -> assertThat(g).containsEntry("stato", "DISPONIBILE").containsEntry("invii", 10)
                        .containsEntry("aperture", 0));

        // Appena prima delle 168 ore dall'ultimo invio riuscito: conta.
        aperture.portaA(inizio.plus(ApertureEmailHttp.FINESTRA).minusSeconds(60));
        aperture.pixel(codice);
        Map<String, Object> dentro = aperture.gruppoPresente(banco, gennaio, GENERE);
        assertThat(dentro).containsEntry("invii", 10).containsEntry("aperture", 1);

        // A 168 ore (fine esclusa) e oltre: il codice è scaduto, la risposta resta la stessa e nulla cambia.
        aperture.portaA(fine.plus(ApertureEmailHttp.FINESTRA));
        Map<String, Object> primaDelloScaduto = aperture.riepilogo(banco);
        aperture.pixel(codice);
        aperture.pixel(codice);
        assertThat(aperture.riepilogo(banco)).as("codice scaduto: riepilogo invariato").isEqualTo(primaDelloScaduto);
        assertThat(aperture.gruppoPresente(banco, gennaio, GENERE)).isEqualTo(dentro);
    }
}
