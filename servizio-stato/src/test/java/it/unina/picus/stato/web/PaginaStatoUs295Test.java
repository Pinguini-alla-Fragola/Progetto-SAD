package it.unina.picus.stato.web;

import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.ERRORE;
import static it.unina.picus.stato.web.ComponenteFinto.Comportamento.OPERATIVO;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;

/**
 * #295, CA-1 e CA-4 lato pagina: la catena che porta i dati all'utente. La pagina servita da {@code /stato/} carica
 * {@code stato.js} come modulo, contiene gli elementi che il modulo riempie (riepilogo, orario, avviso, elenco dei
 * servizi) e indica in {@code data-sorgente} un file dei dati che il servizio pubblica nel formato che il modulo
 * accetta. Lo script servito è lo stesso file che {@code stato-servizi-us295.test.mjs} verifica con i dati di ciascuno
 * stato. Un'istanza sola per la classe, con Rendicontazione guasta per avere un dato non banale.
 */
@Tag("US-295")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("#295 · Pagina di stato: dalla pagina servita ai dati mostrati")
class PaginaStatoUs295Test {
    /** Gli elementi che {@code avviaPagina} cerca con {@code [data-…]} per riepilogo, orario, avviso e servizi. */
    private static final List<String> ELEMENTI = List.of("data-riepilogo", "data-riepilogo-segno",
            "data-riepilogo-testo", "data-riepilogo-orario", "data-avviso", "data-servizi");

    @TempDir
    static Path cartella;

    private ComponenteFinto picus;
    private ComponenteFinto rendicontazione;
    private ComponenteFinto oscuratore;
    private ServizioStatoAvviato servizio;

    @BeforeAll
    void avvia() {
        picus = ComponenteFinto.avvia(OPERATIVO);
        rendicontazione = ComponenteFinto.avvia(ERRORE);
        oscuratore = ComponenteFinto.avvia(OPERATIVO);
        servizio = ServizioStatoAvviato.avvia(cartella, picus, rendicontazione, oscuratore);
        servizio.attendiPrimaRilevazione();
    }

    @AfterAll
    void ferma() {
        for (AutoCloseable risorsa : new AutoCloseable[] {servizio, picus, rendicontazione, oscuratore}) {
            try {
                if (risorsa != null) risorsa.close();
            } catch (Exception e) {
                // Pulizia: un errore qui non cambia l'esito delle prove.
            }
        }
    }

    @Test
    @DisplayName("CA-01 · /stato/ serve la pagina che carica stato.js come modulo e ha gli elementi dello stato")
    void paginaConScriptEdElementi() {
        var risposta = servizio.get("/stato/");
        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(t -> assertThat(t).startsWith("text/html"));
        String html = risposta.body();

        assertThat(tag(html, "script")).as("script della pagina")
                .filteredOn(script -> attributo(script, "src") != null)
                .anySatisfy(script -> {
                    assertThat(URI.create(attributo(script, "src")).getPath()).isEqualTo("stato.js");
                    assertThat(attributo(script, "type")).isEqualTo("module");
                });
        for (String elemento : ELEMENTI) {
            assertThat(Pattern.compile("<[a-z]+\\b[^>]*\\s" + elemento + "[\\s>=]").matcher(html).find())
                    .as("elemento con " + elemento).isTrue();
        }
        assertThat(Pattern.compile("<p\\b[^>]*\\sdata-avviso\\b[^>]*\\shidden\\b").matcher(html).find()
                || Pattern.compile("<p\\b[^>]*\\shidden\\b[^>]*\\sdata-avviso\\b").matcher(html).find())
                .as("l'avviso di stato non aggiornato parte nascosto").isTrue();
    }

    @Test
    @DisplayName("CA-01 · stato.js servito è il modulo verificato dai test della pagina")
    void scriptServito() throws IOException {
        var risposta = servizio.get(servizio.indirizzo("/stato/").resolve("stato.js"));
        assertThat(risposta.statusCode()).isEqualTo(200);
        assertThat(risposta.headers().firstValue("Content-Type")).hasValueSatisfying(t -> assertThat(t).contains("javascript"));
        String atteso = new ClassPathResource("static/stato/stato.js").getContentAsString(StandardCharsets.UTF_8);
        assertThat(risposta.body()).isEqualTo(atteso);
    }

    @Test
    @DisplayName("CA-01 · data-sorgente porta a stato.json, nel formato che la pagina accetta e con il guasto rilevato")
    void sorgenteDati() {
        String html = servizio.get("/stato/").body();
        String body = tag(html, "body").getFirst();
        String sorgente = attributo(body, "data-sorgente");
        assertThat(sorgente).isEqualTo("stato.json");

        URI dati = servizio.indirizzo("/stato/").resolve(sorgente);
        assertThat(dati.getPath()).isEqualTo("/stato/stato.json");
        Map<String, Object> stato = servizio.stato();
        assertThat(stato.get("riepilogo")).as("riepilogo testuale, come richiesto da stato.js").isEqualTo("GUASTO_PARZIALE");
        assertThat(stato.get("componenti")).as("componenti in un array, come richiesto da stato.js").isInstanceOf(List.class);
        assertThat(ServizioStatoAvviato.componente(stato, "rendicontazione").get("stato")).isEqualTo("NON_DISPONIBILE");
    }

    private static List<String> tag(String html, String nome) {
        Matcher m = Pattern.compile("<" + nome + "\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
        return m.results().map(r -> r.group()).toList();
    }

    private static String attributo(String tag, String nome) {
        Matcher m = Pattern.compile("\\s" + Pattern.quote(nome) + "\\s*=\\s*\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }
}
