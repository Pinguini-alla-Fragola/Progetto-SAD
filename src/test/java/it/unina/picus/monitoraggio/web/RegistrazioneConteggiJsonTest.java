package it.unina.picus.monitoraggio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.VoceMisura;
import it.unina.picus.shared.DatiJsonNonValidiException;
import it.unina.picus.shared.LettoreJsonRigoroso;
import tools.jackson.databind.json.JsonMapper;

/** Il corpo dei conteggi trimestrali si legge con il lettore rigoroso condiviso e il lettore dei conteggi. */
@Tag("unit")
@DisplayName("Corpo della registrazione dei conteggi")
class RegistrazioneConteggiJsonTest {

    private final LettoreJsonRigoroso lettore = new LettoreJsonRigoroso(JsonMapper.builder().build());

    @Test
    @DisplayName("Un corpo completo diventa periodo e voci per il servizio")
    void corpoCompleto() {
        var richiesta = leggi(corpo("12")).richiesta();

        assertThat(richiesta.trimestre()).isEqualTo(new Trimestre(2026, 2));
        assertThat(richiesta.voci()).containsExactly(new VoceMisura(7, "MINORI", 12));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"9007199254740992\"", "\"9223372036854775807\""})
    @DisplayName("Un conteggio oltre la precisione intera di JavaScript può arrivare come testo")
    void conteggioComeTesto(String valore) {
        long atteso = Long.parseLong(valore.replace("\"", ""));

        assertThat(leggi(corpo(valore)).richiesta().voci().getFirst().valore()).isEqualTo(atteso);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.5", "1.0", "true", "\"5\"", "\"9007199254740991\"", "\"09007199254740993\"",
            "\"9223372036854775808\"", "9223372036854775808", "\"-9007199254740993\"", "[1]"})
    @DisplayName("Decimali, booleani, testi sotto la soglia o fuori dal long sono errori di formato sulla voce")
    void conteggioNonValido(String valore) {
        var errore = catchThrowableOfType(DatiJsonNonValidiException.class, () -> leggi(corpo(valore)));

        assertThat(errore.campi()).containsExactly(
                Map.entry("voci[0].valore", RegistrazioneConteggiJson.VoceJson.MESSAGGIO_VALORE));
    }

    @Test
    @DisplayName("Un campo radice sconosciuto si segnala sulle voci con il messaggio della struttura")
    void campoSconosciuto() {
        var errore = catchThrowableOfType(DatiJsonNonValidiException.class,
                () -> leggi("{\"anno\":2026,\"trimestre\":2,\"voci\":[],\"note\":\"x\"}"));

        assertThat(errore.campi()).containsExactly(Map.entry("voci", RegistrazioneConteggiJson.MESSAGGIO_STRUTTURA));
    }

    @Test
    @DisplayName("I campi mancanti si segnalano tutti insieme, compresi quelli di ogni voce")
    void campiMancanti() {
        var errore = catchThrowableOfType(DatiConteggiNonValidiException.class,
                () -> leggi("{\"voci\":[{\"misuraId\":7},{\"voce\":\"MINORI\",\"valore\":1}]}").richiesta());

        assertThat(errore.campi()).containsOnly(
                Map.entry("anno", RegistrazioneConteggiJson.MESSAGGIO_ANNO),
                Map.entry("trimestre", RegistrazioneConteggiJson.MESSAGGIO_TRIMESTRE),
                Map.entry("voci[0].voce", RegistrazioneConteggiJson.VoceJson.MESSAGGIO_VOCE),
                Map.entry("voci[0].valore", RegistrazioneConteggiJson.VoceJson.MESSAGGIO_VALORE),
                Map.entry("voci[1].misuraId", RegistrazioneConteggiJson.VoceJson.MESSAGGIO_MISURA));
    }

    @Test
    @DisplayName("Senza voci la richiesta è incompleta")
    void senzaVoci() {
        var errore = catchThrowableOfType(DatiConteggiNonValidiException.class,
                () -> leggi("{\"anno\":2026,\"trimestre\":2,\"voci\":[]}").richiesta());

        assertThat(errore.campi()).containsExactly(Map.entry("voci", RegistrazioneConteggiJson.MESSAGGIO_VOCI));
    }

    private RegistrazioneConteggiJson leggi(String json) {
        return lettore.leggi(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)),
                RegistrazioneConteggiJson.class);
    }

    private static String corpo(String valore) {
        return "{\"anno\":2026,\"trimestre\":2,\"voci\":[{\"misuraId\":7,\"voce\":\"MINORI\",\"valore\":" + valore
                + "}]}";
    }
}
