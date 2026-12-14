package it.unina.picus.monitoraggio.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assumptions.assumeThatCode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Nomi dei file esportati (#481): il taglio a 80 caratteri non spezza le lettere fuori dal piano base e il nome
 * intero, estensione e numero della copia compresi, resta entro i 255 byte che un filesystem Linux ammette.
 */
@Tag("issue-481")
@Tag("unit")
@DisplayName("Nomi dei file delle schede esportate")
class NomeFileEsportazioneTest {

    /** Lunghezza massima, in byte, del nome di un file su un filesystem Linux. */
    private static final int MASSIMO_BYTE_NOME = 255;
    private static final String LETTERA_SUPPLEMENTARE = "𐐀";
    private static final String CINQUANTA = LETTERA_SUPPLEMENTARE.repeat(50);
    private static final String INTESTATARIO_LUNGO = CINQUANTA + " " + CINQUANTA;
    private static final String SCHEDA_LUNGA = "Scheda " + INTESTATARIO_LUNGO + " 2026 T3";

    @TempDir
    private Path cartella;

    @Test
    @DisplayName("Al limite di 80 caratteri la coppia surrogata resta intera e il nome entra nello ZIP")
    void tagliaSenzaSpezzareLaCoppia() {
        String nome = EsportazioneSchede.nomeFile("A".repeat(79) + LETTERA_SUPPLEMENTARE + " B Rossi", ".xlsx");

        assertThat(nome).isEqualTo("A".repeat(79) + LETTERA_SUPPLEMENTARE + ".xlsx");
        assertThat(StandardCharsets.UTF_8.newEncoder().canEncode(nome)).isTrue();
        assertThatCode(() -> scriviVoce("operatori/" + nome)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un surrogato spaiato già salvato diventa uno spazio, come gli altri caratteri vietati")
    void surrogatoSpaiato() {
        String nome = EsportazioneSchede.nomeFile("Anna\uD800 Rossi", ".xlsx");

        assertThat(nome).isEqualTo("Anna Rossi.xlsx");
        assertThatCode(() -> scriviVoce(nome)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un nome breve resta com'è, con le sue lettere supplementari")
    void nomeBreve() {
        assertThat(EsportazioneSchede.nomeFile("Scheda " + LETTERA_SUPPLEMENTARE + " Rossi 2026 T3", ".xlsx"))
                .isEqualTo("Scheda " + LETTERA_SUPPLEMENTARE + " Rossi 2026 T3.xlsx");
    }

    @Test
    @DisplayName("Nome e cognome di 50 lettere supplementari: tagliato sul confine di una lettera entro 255 byte")
    void entroIlLimiteInByte() {
        String nome = EsportazioneSchede.nomeFile(SCHEDA_LUNGA, ".xlsx");

        assertThat(nome).isEqualTo("Scheda " + CINQUANTA + " " + LETTERA_SUPPLEMENTARE.repeat(10) + ".xlsx");
        assertThat(nome.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(MASSIMO_BYTE_NOME);
    }

    @Test
    @DisplayName("Omonimi con nomi lunghi: file distinti, ciascuno entro 255 byte con il numero della copia")
    void omonimiEntroIlLimite() {
        Set<String> usati = new HashSet<>();

        String primo = EsportazioneSchede.unico("operatori/", INTESTATARIO_LUNGO, usati);
        String secondo = EsportazioneSchede.unico("operatori/", INTESTATARIO_LUNGO, usati);
        String inAltraCartella = EsportazioneSchede.unico("opt/", INTESTATARIO_LUNGO, usati);

        assertThat(secondo).isNotEqualTo(primo).startsWith("operatori/").endsWith(" (2).xlsx");
        assertThat(inAltraCartella).isEqualTo("opt/" + primo.substring("operatori/".length()));
        assertThat(List.of(primo, secondo)).allSatisfy(voce -> assertThat(voce.substring("operatori/".length())
                .getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(MASSIMO_BYTE_NOME));
    }

    @Test
    @DisplayName("I file con questi nomi si creano davvero, anche il secondo omonimo")
    void siCreanoSulFilesystem() throws IOException {
        assumeThatCode(() -> cartella.resolve(LETTERA_SUPPLEMENTARE))
                .as("La JVM di prova non codifica i nomi dei file in Unicode").doesNotThrowAnyException();
        Set<String> usati = new HashSet<>();
        EsportazioneSchede.unico("", INTESTATARIO_LUNGO, usati);

        assertThat(Files.createFile(cartella.resolve(EsportazioneSchede.nomeFile(SCHEDA_LUNGA, ".xlsx")))).exists();
        assertThat(Files.createFile(cartella.resolve(EsportazioneSchede.unico("", INTESTATARIO_LUNGO, usati))))
                .exists();
    }

    private static void scriviVoce(String nome) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new ByteArrayOutputStream())) {
            zip.putNextEntry(new ZipEntry(nome));
            zip.closeEntry();
        }
    }
}
