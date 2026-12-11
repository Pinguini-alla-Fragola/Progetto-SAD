package it.unina.picus.richieste.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.LettoreJsonRigoroso;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lettura del corpo di invio (#48, criteri 1, 3 e 4 della #99): solo i campi del modulo, tipi
 * controllati dal lettore rigoroso condiviso e messaggi d'errore che non riportano mai i valori ricevuti.
 */
@Tag("unit")
@DisplayName("Lettura del corpo JSON di invio")
class InvioRichiestaJsonTest {

    private static final LettoreJsonRigoroso LETTORE = new LettoreJsonRigoroso(JsonMapper.builder().build());

    @Test
    @DisplayName("Un corpo con i soli campi ammessi produce i dati di invio")
    void corpoValido() {
        var dati = leggi("{\"misuraId\":3,\"tipoDestinatario\":\"NUCLEO\",\"comuneCodice\":\"napoli\","
                + "\"description\":\"Bisogno generico\"}").dati();

        assertThat(dati).isEqualTo(new DatiInvio(3L, TipoDestinatario.NUCLEO, "napoli", "Bisogno generico"));
    }

    @Test
    @DisplayName("La description è facoltativa")
    void descriptionFacoltativa() {
        var dati = leggi("{\"misuraId\":7,\"tipoDestinatario\":\"PERSONA\",\"comuneCodice\":\"portici\"}").dati();

        assertThat(dati).isEqualTo(new DatiInvio(7L, TipoDestinatario.PERSONA, "portici", null));
    }

    @Test
    @DisplayName("Il numero di persone del nucleo, se indicato, passa ai dati di invio")
    void personeNucleo() {
        var dati = leggi("{\"misuraId\":3,\"tipoDestinatario\":\"NUCLEO\",\"comuneCodice\":\"napoli\","
                + "\"personeNucleo\":4}").dati();

        assertThat(dati).isEqualTo(new DatiInvio(3L, TipoDestinatario.NUCLEO, "napoli", null, 4));
    }

    @ParameterizedTest(name = "campo {0}")
    @ValueSource(strings = {"codiceFiscale", "nomeAssistito", "titolareId", "stato", "id", "erogatoreId"})
    @DisplayName("Un campo non previsto respinge l'intero corpo senza riportarne il valore")
    void campoExtra(String campo) {
        String corpo = "{\"misuraId\":1,\"tipoDestinatario\":\"PERSONA\",\"comuneCodice\":\"napoli\",\""
                + campo + "\":\"VALORE-SINTETICO-RISERVATO\"}";

        assertThatThrownBy(() -> leggi(corpo))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, ex -> {
                    assertThat(ex.campi()).containsOnlyKeys("richiesta");
                    assertThat(ex.campi().values()).noneMatch(m -> m.contains("VALORE-SINTETICO-RISERVATO"));
                    assertThat(ex.getMessage()).doesNotContain("VALORE-SINTETICO-RISERVATO");
                });
    }

    @Test
    @DisplayName("Un corpo null è respinto come illeggibile, senza campi")
    void corpoNull() {
        assertThatThrownBy(() -> leggi("null"))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class,
                        ex -> assertThat(ex.campi()).isEmpty());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "{\"misuraId\":\"1\"}|misuraId",
            "{\"misuraId\":1.5}|misuraId",
            "{\"tipoDestinatario\":\"FAMIGLIA\"}|tipoDestinatario",
            "{\"tipoDestinatario\":\" PERSONA \"}|tipoDestinatario",
            "{\"tipoDestinatario\":\"NUCLEO \"}|tipoDestinatario",
            "{\"personeNucleo\":\"2\"}|personeNucleo",
            "{\"personeNucleo\":2.5}|personeNucleo",
            "{\"personeNucleo\":true}|personeNucleo",
            "{\"personeNucleo\":2147483648}|personeNucleo",
            "{\"comuneCodice\":42}|comuneCodice",
            "{\"description\":99}|description"})
    @DisplayName("Un tipo errato è segnalato sul campo, senza il valore")
    void tipoErrato(String corpo, String campo) {
        assertThatThrownBy(() -> leggi(corpo))
                .isInstanceOfSatisfying(DatiJsonNonValidiException.class, ex -> {
                    assertThat(ex.campi()).containsOnlyKeys(campo);
                    assertThat(ex.campi().values()).noneMatch(m -> m.contains("FAMIGLIA") || m.contains("42"));
                });
    }

    @Test
    @DisplayName("Un corpo vuoto segnala tutti i campi obbligatori mancanti")
    void campiObbligatoriMancanti() {
        assertThatThrownBy(() -> leggi("{}").dati())
                .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class, ex -> assertThat(ex.campi())
                        .containsOnlyKeys("misuraId", "tipoDestinatario", "comuneCodice"));
    }

    @Test
    @DisplayName("Idempotency-Key: assente, UUID canonico o maiuscolo sono accettati")
    void riferimentoValido() {
        UUID riferimento = UUID.randomUUID();

        assertThat(InvioRichiestaJson.riferimento(null)).isNull();
        assertThat(InvioRichiestaJson.riferimento(riferimento.toString())).isEqualTo(riferimento);
        assertThat(InvioRichiestaJson.riferimento(riferimento.toString().toUpperCase())).isEqualTo(riferimento);
    }

    @ParameterizedTest(name = "riferimento \"{0}\"")
    @ValueSource(strings = {"", "non-un-uuid", "1-1-1-1-1", "123e4567e89b12d3a456426614174000"})
    @DisplayName("Idempotency-Key non canonico è un dato non valido")
    void riferimentoNonValido(String valore) {
        assertThatThrownBy(() -> InvioRichiestaJson.riferimento(valore))
                .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                        ex -> assertThat(ex.campi()).containsOnlyKeys("riferimentoInvio"));
    }

    private static InvioRichiestaJson leggi(String corpo) {
        return LETTORE.leggi(new ByteArrayInputStream(corpo.getBytes(StandardCharsets.UTF_8)),
                InvioRichiestaJson.class);
    }
}
