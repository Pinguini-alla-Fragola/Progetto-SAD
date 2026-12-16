package it.unina.picus.comunicazioni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.attoparser.dom.Element;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;

import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ClientHttp;
import it.unina.picus.shared.DocumentoHtml;

/*
C6 della #324 (US-262, contratto della #680), parte pubblica: la privacy policy descrive cosa registra il clic sul
pulsante dell'email, cosa vede il Banco e che il clic non è una conferma di lettura. Le informative di collaudo sono
pubbliche, prima dell'accesso, solo con il profilo demo (#422): la prova lo attiva con le stesse proprietà della suite
dell'Aiuto in demo, così ne riusa il contesto. Solo lettura.
*/
@Tag("US-262")
@DisplayName("US-262 · C6 · La privacy policy descrive il clic sul pulsante dell'email")
@ActiveProfiles("demo")
@TestPropertySource(properties = {"PICUS_DEMO_PASSWORD=Password-di-prova-1", "picus.utenze.resta-connesso.durata=36h"})
class PrivacyClicBlackBoxTest extends BlackBoxPostgresTest {

    @Autowired
    private WebApplicationContext web;

    @Test
    @DisplayName("C6 · Privacy policy pubblica: cosa registra il clic, cosa vede il Banco, il clic non è una conferma"
            + " di lettura")
    void privacyPolicy() throws Exception {
        MockHttpServletResponse risposta = new ClientHttp(web).esegui(get("/aiuto/privacy-policy")
                .accept(MediaType.TEXT_HTML));
        assertThat(risposta.getStatus()).as("pagina pubblica in demo").isEqualTo(200);

        List<Element> sezioni = DocumentoHtml.di(risposta.getContentAsString(StandardCharsets.UTF_8)).tutti("section")
                .stream().filter(sezione -> "email".equals(sezione.getAttributeValue("id"))).toList();
        assertThat(sezioni).as("sezione sulle email").hasSize(1);
        List<String> paragrafi = DocumentoHtml.dentro(sezioni.getFirst(), "p").stream()
                .map(DocumentoHtml::testo).toList();

        assertThat(paragrafi).as("apertura della sola email").anySatisfy(testo -> assertThat(testo)
                .contains("PICUS non registra l’apertura", "codice casuale diverso per ciascun destinatario"));
        assertThat(paragrafi).as("primo clic del destinatario autenticato").anySatisfy(testo -> assertThat(testo)
                .contains("l’accesso con l’account destinatario", "la data e l’ora del primo clic valido",
                        "Clic ripetuti", "non aumentano il conteggio"));
        assertThat(paragrafi).as("totali per comunicazione visibili al Banco").anySatisfy(testo -> assertThat(testo)
                .contains("Per ogni comunicazione", "a quanti destinatari PICUS ha inviato",
                        "quanti lo hanno usato", "Il riepilogo non mostra i nomi"));
        assertThat(paragrafi).as("conferma di lettura distinta dal clic").anySatisfy(testo -> assertThat(testo)
                .contains("Il clic non è una conferma di lettura", "Il Banco vede quale account ha confermato e quando"));
    }
}
