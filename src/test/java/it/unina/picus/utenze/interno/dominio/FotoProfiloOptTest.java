package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.utenze.interno.applicazione.SediOptApi.FotoOpt;

@Tag("unit")
@DisplayName("Foto profilo dell'OPT: controllo e ricodifica")
class FotoProfiloOptTest {

    /** Lato di un'immagine più piccola del quadrato salvato. */
    private static final int LATO_PICCOLO = 80;
    private static final int ALTEZZA_PICCOLA = 120;
    /** Un PNG tagliato a metà dell'intestazione. */
    private static final int BYTE_DEL_FILE_ROVINATO = 40;

    @Test
    @DisplayName("Due foto con lo stesso tipo e gli stessi byte sono uguali, interne e pubbliche")
    void fotoConGliStessiByteHannoLoStessoValore() {
        var foto = new FotoProfiloOpt.Foto("image/png", new byte[] {1, 2});
        var copia = new FotoProfiloOpt.Foto("image/png", new byte[] {1, 2});
        assertThat(foto).isEqualTo(copia).hasSameHashCodeAs(copia);
        assertThat(foto).isNotEqualTo(new FotoProfiloOpt.Foto("image/png", new byte[] {2, 1}));

        var pubblica = new FotoOpt("image/png", new byte[] {1, 2}, 1);
        var copiaPubblica = new FotoOpt("image/png", new byte[] {1, 2}, 1);
        assertThat(pubblica).isEqualTo(copiaPubblica).hasSameHashCodeAs(copiaPubblica);
        assertThat(pubblica).isNotEqualTo(new FotoOpt("image/png", new byte[] {1, 2}, 2));
    }

    @Test
    @DisplayName("Un JPEG rettangolare diventa un quadrato JPEG di 192 pixel")
    void jpegRitagliatoERidotto() throws IOException {
        var foto = FotoProfiloOpt.normalizza(immagine(1200, 800, false, "jpeg"));

        assertThat(foto.tipoMime()).isEqualTo("image/jpeg");
        BufferedImage letta = ImageIO.read(new ByteArrayInputStream(foto.contenuto()));
        assertThat(letta).extracting(BufferedImage::getWidth, BufferedImage::getHeight)
                .containsExactly(FotoProfiloOpt.LATO, FotoProfiloOpt.LATO);
    }

    @Test
    @DisplayName("Un PNG con trasparenza resta PNG; un'immagine piccola non si ingrandisce")
    void pngTrasparentePiccolo() throws IOException {
        var foto = FotoProfiloOpt.normalizza(immagine(LATO_PICCOLO, ALTEZZA_PICCOLA, true, "png"));

        assertThat(foto.tipoMime()).isEqualTo("image/png");
        BufferedImage letta = ImageIO.read(new ByteArrayInputStream(foto.contenuto()));
        assertThat(letta.getWidth()).as("larghezza originale, senza ingrandire").isEqualTo(LATO_PICCOLO);
        assertThat(letta.getColorModel().hasAlpha()).as("trasparenza conservata").isTrue();
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("fileRifiutati")
    @DisplayName("File vuoti, troppo grandi o di altro tipo sono rifiutati sul campo foto, con il motivo")
    void fileRifiutati(byte[] contenuto, String messaggio) {
        assertThatThrownBy(() -> FotoProfiloOpt.normalizza(contenuto))
                .isInstanceOfSatisfying(SedeOptNonValidaException.class,
                        e -> assertThat(e.campo()).isEqualTo(FotoProfiloOpt.CAMPO))
                .hasMessage(messaggio);
    }

    static Stream<Arguments> fileRifiutati() {
        return Stream.of(
                Arguments.of(new byte[0], "Scegli un'immagine"),
                Arguments.of(new byte[FotoProfiloOpt.MASSIMO_BYTE + 1], "L'immagine supera i 2 MB"),
                Arguments.of("GIF89a".getBytes(StandardCharsets.US_ASCII), "Usa un'immagine PNG o JPEG"));
    }

    @Test
    @DisplayName("Un file rovinato è rifiutato sul campo foto")
    void fileRovinato() throws IOException {
        byte[] rovinato = Arrays.copyOf(immagine(50, 50, false, "png"), BYTE_DEL_FILE_ROVINATO);

        assertThatThrownBy(() -> FotoProfiloOpt.normalizza(rovinato))
                .isInstanceOfSatisfying(SedeOptNonValidaException.class,
                        e -> assertThat(e.campo()).isEqualTo(FotoProfiloOpt.CAMPO));
    }

    @Test
    @DisplayName("Un'immagine con troppi pixel dichiarati è rifiutata prima di decodificarla")
    void troppiPixel() throws IOException {
        byte[] png = immagine(10, 10, false, "png");
        // Intestazione IHDR: larghezza e altezza a 65535 pixel, senza ricalcolare il CRC.
        png[16] = 0; png[17] = 0; png[18] = (byte) 0xFF; png[19] = (byte) 0xFF;
        png[20] = 0; png[21] = 0; png[22] = (byte) 0xFF; png[23] = (byte) 0xFF;

        assertThatThrownBy(() -> FotoProfiloOpt.normalizza(png)).isInstanceOf(SedeOptNonValidaException.class);
    }

    private static byte[] immagine(int larghezza, int altezza, boolean trasparente, String formato)
            throws IOException {
        var immagine = new BufferedImage(larghezza, altezza,
                trasparente ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < larghezza; x++) {
            for (int y = 0; y < altezza; y++) {
                int alfa = trasparente && x < 5 ? 0x00 : 0xFF;
                immagine.setRGB(x, y, alfa << 24 | (x * 7 % 255) << 16 | (y * 3 % 255) << 8);
            }
        }
        var uscita = new ByteArrayOutputStream();
        ImageIO.write(immagine, formato, uscita);
        return uscita.toByteArray();
    }
}
