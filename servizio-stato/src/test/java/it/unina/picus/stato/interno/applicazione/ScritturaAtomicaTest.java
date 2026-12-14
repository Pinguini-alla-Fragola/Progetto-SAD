package it.unina.picus.stato.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** DUP-116: una sola scrittura atomica per tutti gli archivi. */
@DisplayName("Scrittura atomica degli archivi")
class ScritturaAtomicaTest {

    @TempDir
    Path cartella;

    @Test
    @DisplayName("Crea le cartelle, sostituisce il file e non lascia il temporaneo")
    void sostituisceSenzaTemporaneo() throws Exception {
        Path file = cartella.resolve("sotto").resolve("archivio.json");
        ScritturaAtomica.scrivi(file, "[1]".getBytes(StandardCharsets.UTF_8));
        ScritturaAtomica.scrivi(file, "[2]".getBytes(StandardCharsets.UTF_8));

        assertThat(file).hasContent("[2]");
        assertThat(ScritturaAtomica.temporaneo(file)).doesNotExist();
    }

    @Test
    @DisplayName("Preparare non tocca il file definitivo finché non si sostituisce")
    void prepararePrimaDiSostituire() throws Exception {
        Path file = cartella.resolve("archivio.json");
        Files.writeString(file, "vecchio");
        Path temporaneo = ScritturaAtomica.prepara(file, "nuovo".getBytes(StandardCharsets.UTF_8));
        assertThat(file).hasContent("vecchio");

        ScritturaAtomica.sostituisci(temporaneo, file);
        assertThat(file).hasContent("nuovo");
    }
}
