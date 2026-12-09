package it.unina.picus.monitoraggio.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Nomi dei file esportati (#481): il taglio a 80 caratteri non spezza le lettere fuori dal piano base. */
@Tag("unit")
@Tag("issue-481")
@DisplayName("Nomi dei file delle schede esportate")
class NomeFileEsportazioneTest {

    private static final String LETTERA_SUPPLEMENTARE = "𐐀";

    @Test
    @DisplayName("Al limite di 80 caratteri la coppia surrogata resta intera e il nome entra nello ZIP")
    void tagliaSenzaSpezzareLaCoppia() {
        String nome = EsportazioneSchede.nomeFile("A".repeat(79) + LETTERA_SUPPLEMENTARE + " B Rossi");

        assertThat(nome).isEqualTo("A".repeat(79) + LETTERA_SUPPLEMENTARE);
        assertThat(nome.codePointCount(0, nome.length())).isEqualTo(80);
        assertThat(StandardCharsets.UTF_8.newEncoder().canEncode(nome)).isTrue();
        assertThatCode(() -> scriviVoce("operatori/" + nome + ".xlsx")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un surrogato spaiato già salvato diventa uno spazio, come gli altri caratteri vietati")
    void surrogatoSpaiato() {
        String nome = EsportazioneSchede.nomeFile("Anna\uD800 Rossi");

        assertThat(nome).isEqualTo("Anna Rossi");
        assertThatCode(() -> scriviVoce(nome + ".xlsx")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un nome breve resta com'è, con le sue lettere supplementari")
    void nomeBreve() {
        assertThat(EsportazioneSchede.nomeFile("Scheda " + LETTERA_SUPPLEMENTARE + " Rossi 2026 T3"))
                .isEqualTo("Scheda " + LETTERA_SUPPLEMENTARE + " Rossi 2026 T3");
    }

    private static void scriviVoce(String nome) throws Exception {
        try (ZipOutputStream zip = new ZipOutputStream(new ByteArrayOutputStream())) {
            zip.putNextEntry(new ZipEntry(nome));
            zip.closeEntry();
        }
    }
}
