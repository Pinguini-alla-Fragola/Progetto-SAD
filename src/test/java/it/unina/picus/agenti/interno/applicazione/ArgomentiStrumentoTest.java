package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("Assistenti AI: argomenti degli strumenti e loro schema")
@Tag("unit")
@Tag("task-607")
class ArgomentiStrumentoTest {

    @Test
    @DisplayName("Ogni argomento si legge con il suo tipo; mancante o vuoto vale il predefinito")
    void letture() {
        UUID id = UUID.randomUUID();
        ArgomentiStrumento argomenti = new ArgomentiStrumento(Map.of("testo", "  ciao ", "vuoto", " ",
                "id", id.toString(), "numero", 5, "decimale_intero", 4.0, "data", "2026-12-13", "vero", true,
                "stato", "APERTA"));

        assertThat(argomenti.testo("testo")).contains("ciao");
        assertThat(argomenti.testo("vuoto")).isEmpty();
        assertThat(argomenti.testo("assente")).isEmpty();
        assertThat(argomenti.identificativo("id")).isEqualTo(id);
        assertThat(argomenti.intero("numero", 1, 10, 3)).isEqualTo(5);
        assertThat(argomenti.intero("decimale_intero", 1, 10, 3)).isEqualTo(4);
        assertThat(argomenti.intero("assente", 1, 10, 3)).isEqualTo(3);
        assertThat(argomenti.data("data")).contains(LocalDate.of(2026, 12, 13));
        assertThat(argomenti.vero("vero", false)).isTrue();
        assertThat(argomenti.vero("assente", false)).isFalse();
        assertThat(argomenti.scelta("stato", Set.of("APERTA", "CHIUSA"))).contains("APERTA");
    }

    @Test
    @DisplayName("Anche senza la validazione dello schema la ricerca applica i limiti del sito")
    void limitiRicerca() {
        String dieciParole = "a b c d e f g h i j";
        var argomenti = new ArgomentiStrumento(Map.of("lungo", "a".repeat(101),
                "limite", "a".repeat(100), "ripetute", "  " + dieciParole + " A ",
                "troppe", dieciParole + " k", "controllo", "a\nb"));

        assertThat(argomenti.ricerca("assente")).isEmpty();
        assertThat(argomenti.ricerca("limite")).hasSize(100);
        assertThat(argomenti.ricerca("ripetute")).isEqualTo(dieciParole + " A");
        assertMessaggio(() -> argomenti.ricerca("lungo"), "Cerca al massimo 100 caratteri");
        assertMessaggio(() -> argomenti.ricerca("troppe"), "Cerca al massimo 10 parole");
        assertMessaggio(() -> argomenti.ricerca("controllo"), "caratteri non ammessi");
    }

    @Test
    @DisplayName("Tipi sbagliati e valori fuori dai limiti hanno un messaggio per il modello")
    void erroriDiTipo() {
        ArgomentiStrumento argomenti = new ArgomentiStrumento(Map.of("numero", "5", "decimale", 2.5, "grande", 11,
                "id", "non-un-uuid", "data", "13/12/2026", "vero", "sì", "stato", "ALTRO", "lista", List.of()));

        assertMessaggio(() -> argomenti.intero("numero", 1, 10, 3), "deve essere un numero intero");
        assertMessaggio(() -> argomenti.intero("decimale", 1, 10, 3), "deve essere un numero intero");
        assertMessaggio(() -> argomenti.intero("grande", 1, 10, 3), "deve essere tra 1 e 10");
        assertMessaggio(() -> argomenti.identificativo("id"), "non è un identificativo valido");
        assertMessaggio(() -> argomenti.identificativo("assente"), "Manca l'argomento assente");
        assertMessaggio(() -> argomenti.data("data"), "AAAA-MM-GG");
        assertMessaggio(() -> argomenti.vero("vero", false), "true o false");
        assertMessaggio(() -> argomenti.scelta("stato", Set.of("CHIUSA", "APERTA")), "solo: APERTA, CHIUSA");
        assertMessaggio(() -> argomenti.testo("lista"), "deve essere un testo");
    }

    @Test
    @DisplayName("Gli argomenti non dichiarati sono respinti; i null e un elenco assente valgono come nessuno")
    void soloDichiarati() {
        Map<String, Object> conNull = new HashMap<>();
        conNull.put("zeta", null);
        conNull.put("alfa", 1);

        assertThat(new ArgomentiStrumento(null).soloTra(Set.of()).testo("x")).isEmpty();
        assertThat(new ArgomentiStrumento(conNull).soloTra(Set.of("alfa")).intero("alfa", 0, 5, 0)).isEqualTo(1);
        assertThatThrownBy(() -> new ArgomentiStrumento(Map.of("beta", 1, "alfa", 2)).soloTra(Set.of()))
                .isInstanceOf(StrumentoNonEseguibileException.class)
                .hasMessage("Argomento non previsto: alfa.");
    }

    @Test
    @DisplayName("Lo schema è un oggetto chiuso con proprietà tipizzate e obbligatorie")
    void schema() {
        Map<String, Object> schema = SchemaArgomenti.oggetto()
                .identificativo("richiesta", "La richiesta", true)
                .scelta("stato", "Lo stato", List.of("APERTA", "CHIUSA"), false)
                .intero("pagina", "La pagina", 1, 50)
                .data("dal", "Dal giorno", false)
                .testo("cerca", "Testo da cercare", false)
                .vero("archiviate", "Anche le archiviate")
                .mappa();

        assertThat(schema).containsEntry("type", "object").containsEntry("additionalProperties", false)
                .containsEntry("required", List.of("richiesta"));
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> proprieta = (Map<String, Map<String, Object>>) schema.get("properties");
        assertThat(proprieta).containsOnlyKeys("richiesta", "stato", "pagina", "dal", "cerca", "archiviate");
        assertThat(proprieta.get("richiesta")).containsEntry("format", "uuid");
        assertThat(proprieta.get("stato")).containsEntry("enum", List.of("APERTA", "CHIUSA"));
        assertThat(proprieta.get("pagina")).containsEntry("minimum", 1).containsEntry("maximum", 50);
        assertThat(proprieta.get("dal")).containsEntry("format", "date");
        assertThat(proprieta.get("archiviate")).containsEntry("type", "boolean");
        assertThat(SchemaArgomenti.oggetto().mappa()).doesNotContainKey("required");
        assertThatThrownBy(() -> SchemaArgomenti.oggetto().testo("a", "A", false).testo("a", "A", true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertMessaggio(org.assertj.core.api.ThrowableAssert.ThrowingCallable chiamata,
            String parte) {
        assertThatThrownBy(chiamata).isInstanceOf(StrumentoNonEseguibileException.class).hasMessageContaining(parte);
    }
}
