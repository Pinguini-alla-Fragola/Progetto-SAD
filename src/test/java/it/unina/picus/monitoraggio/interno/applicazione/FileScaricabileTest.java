package it.unina.picus.monitoraggio.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("File da scaricare")
class FileScaricabileTest {

    @Test
    @DisplayName("Due file con nome, tipo e byte uguali sono uguali; il testo riporta la dimensione e non i byte")
    void uguaglianzaSulContenuto() {
        FileScaricabile file = new FileScaricabile("Totali.xlsx", FileScaricabile.XLSX, new byte[] {1, 2, 3});

        assertThat(file).isEqualTo(new FileScaricabile("Totali.xlsx", FileScaricabile.XLSX, new byte[] {1, 2, 3}))
                .hasSameHashCodeAs(new FileScaricabile("Totali.xlsx", FileScaricabile.XLSX, new byte[] {1, 2, 3}))
                .isNotEqualTo(new FileScaricabile("Totali.xlsx", FileScaricabile.XLSX, new byte[] {1, 2, 4}))
                .isNotEqualTo(new FileScaricabile("Totali.zip", FileScaricabile.ZIP, new byte[] {1, 2, 3}));
        assertThat(file).hasToString("FileScaricabile[nome=Totali.xlsx, tipo=" + FileScaricabile.XLSX
                + ", dimensioneByte=3]");
        assertThatNullPointerException().isThrownBy(() -> new FileScaricabile("vuoto", FileScaricabile.ZIP, null));
    }
}
