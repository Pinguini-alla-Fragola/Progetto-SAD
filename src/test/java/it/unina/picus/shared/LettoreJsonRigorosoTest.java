package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

@Tag("unit")
@DisplayName("Lettore JSON rigoroso condiviso")
class LettoreJsonRigorosoTest {

    enum Tipo { PERSONA, NUCLEO }

    @JsonRigoroso(messaggio = "Struttura della voce non valida")
    record Voce(@FormatoJson("Misura numerica") Long misuraId, @FormatoJson("Voce testuale") String voce) {}

    @JsonRigoroso(campo = "modulo", messaggio = "Solo i campi del modulo")
    record Modulo(@FormatoJson("Anno intero") Integer anno,
                  @FormatoJson("Testo") String testo,
                  @FormatoJson("Vero o falso") Boolean scelta,
                  @FormatoJson("PERSONA o NUCLEO") Tipo tipo,
                  @FormatoJson("Elenco di testi") List<String> gruppo,
                  @FormatoJson("Almeno una voce") List<Voce> voci,
                  @FormatoJson(value = "Comune testuale", campo = "comune") String comuneCodice,
                  String senzaMessaggio) {}

    record NonAnnotato(String testo) {}

    private final LettoreJsonRigoroso lettore = new LettoreJsonRigoroso(
            JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build());

    @Test
    @DisplayName("Un corpo con tutti i tipi ammessi si legge nel record")
    void leggeUnCorpoValido() {
        Modulo letto = leggi("{\"anno\":2031,\"testo\":\"a\",\"scelta\":true,\"tipo\":\"NUCLEO\","
                + "\"gruppo\":[\"x\"],\"voci\":[{\"misuraId\":3,\"voce\":\"A\"}]}");

        assertThat(letto).isEqualTo(new Modulo(2031, "a", true, Tipo.NUCLEO, List.of("x"),
                List.of(new Voce(3L, "A")), null, null));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("Un errore di formato va sul campo, con il messaggio dichiarato nel record")
    @CsvSource(delimiter = '|', value = {
            "{\"anno\":2031.5}|anno|Anno intero",
            "{\"anno\":\"2031\"}|anno|Anno intero",
            "{\"anno\":99999999999}|anno|Anno intero",
            "{\"testo\":5}|testo|Testo",
            "{\"testo\":true}|testo|Testo",
            "{\"testo\":{}}|testo|Testo",
            "{\"scelta\":\"true\"}|scelta|Vero o falso",
            "{\"scelta\":1}|scelta|Vero o falso",
            "{\"tipo\":0}|tipo|PERSONA o NUCLEO",
            "{\"tipo\":\"persona\"}|tipo|PERSONA o NUCLEO",
            "{\"tipo\":\" PERSONA \"}|tipo|PERSONA o NUCLEO",
            "{\"tipo\":\"NUCLEO \"}|tipo|PERSONA o NUCLEO",
            "{\"tipo\":\"\\tNUCLEO\"}|tipo|PERSONA o NUCLEO",
            "{\"tipo\":\"\"}|tipo|PERSONA o NUCLEO",
            "{\"gruppo\":[\"a\",5]}|gruppo|Elenco di testi",
            "{\"gruppo\":\"a\"}|gruppo|Elenco di testi",
            "{\"voci\":{}}|voci|Almeno una voce",
            "{\"voci\":[5]}|voci[0]|Struttura della voce non valida",
            "{\"voci\":[{\"misuraId\":1},{\"misuraId\":1.5}]}|voci[1].misuraId|Misura numerica",
            "{\"voci\":[{\"voce\":7}]}|voci[0].voce|Voce testuale",
            "{\"voci\":[{\"altro\":1}]}|voci[0]|Struttura della voce non valida",
            "{\"gruppo\":[\"a\",null]}|gruppo|Elenco di testi",
            "{\"voci\":[null]}|voci[0]|Struttura della voce non valida",
            "{\"comuneCodice\":5}|comune|Comune testuale",
            "{\"senzaMessaggio\":1}|senzaMessaggio|Solo i campi del modulo",
            "{\"estraneo\":1}|modulo|Solo i campi del modulo"})
    void unErroreDiFormatoVaSulCampoConIlMessaggioDelRecord(String corpo, String campo, String messaggio) {
        assertThatThrownBy(() -> leggi(corpo))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, ex -> {
                    assertThat(ex.campi()).isEqualTo(Map.of(campo, messaggio));
                    assertThat(ex.getMessage()).isEqualTo(ErroriFormatoApi.FORMATO_NON_VALIDO);
                });
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"null", "[]", "5", "", "{\"anno\":1,\"anno\":2}",
            "{\"voci\":[{\"voce\":\"a\",\"voce\":\"b\"}]}", "{\"anno\":1} {}", "{\"anno\":", "{anno:1}"})
    @DisplayName("Un corpo illeggibile o che non è un oggetto non indica alcun campo")
    void unCorpoIlleggibileNonIndicaCampi(String corpo) {
        assertThatThrownBy(() -> leggi(corpo))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, ex -> {
                    assertThat(ex.campi()).isEmpty();
                    assertThat(ex.getMessage()).isEqualTo(ErroriFormatoApi.FORMATO_NON_VALIDO);
                });
    }

    @Test
    @DisplayName("Il messaggio non riporta mai il valore ricevuto")
    void nessunValoreNelMessaggio() {
        assertThatThrownBy(() -> leggi("{\"testo\":12345678}"))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class,
                        ex -> assertThat(ex.campi().toString()).doesNotContain("12345678"));
    }

    @Test
    @DisplayName("Un record senza @JsonRigoroso non si legge")
    void unTipoNonAnnotatoNonSiLegge() {
        var corpo = new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> lettore.leggi(corpo, NonAnnotato.class)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Corpo facoltativo: assente è null, presente si legge solo se dichiarato JSON")
    void corpoFacoltativo() {
        assertThat(lettore.leggiFacoltativo(new MockHttpServletRequest("POST", "/"), Modulo.class)).as("assente")
                .isNull();

        var json = richiesta("application/json", "{\"anno\":2031}");
        assertThat(lettore.leggiFacoltativo(json, Modulo.class).anno()).as("JSON").isEqualTo(2031);

        var derivato = richiesta("application/merge-patch+json", "{\"anno\":2031}");
        assertThat(lettore.leggiFacoltativo(derivato, Modulo.class).anno()).as("tipo derivato da JSON").isEqualTo(2031);

        var testo = richiesta("text/plain", "{\"anno\":2031}");
        assertThatThrownBy(() -> lettore.leggiFacoltativo(testo, Modulo.class))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE));

        var estraneo = richiesta("application/json", "{\"x\":1}");
        assertThatThrownBy(() -> lettore.leggiFacoltativo(estraneo, Modulo.class))
                .isInstanceOf(DatiJsonNonValidiException.class);
    }

    private Modulo leggi(String corpo) {
        return lettore.leggi(new ByteArrayInputStream(corpo.getBytes(StandardCharsets.UTF_8)), Modulo.class);
    }

    private static MockHttpServletRequest richiesta(String tipo, String corpo) {
        var richiesta = new MockHttpServletRequest("POST", "/");
        richiesta.setContentType(tipo);
        richiesta.setContent(corpo.getBytes(StandardCharsets.UTF_8));
        return richiesta;
    }
}
