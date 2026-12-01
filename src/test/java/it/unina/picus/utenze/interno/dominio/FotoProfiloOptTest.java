package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.SedeOptNonValidaException;
import it.unina.picus.utenze.api.SediOptApi.FotoOpt;

@DisplayName("Foto profilo dell'OPT: controllo e ricodifica")
class FotoProfiloOptTest {

    @Test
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
        assertThat(letta.getWidth()).isEqualTo(FotoProfiloOpt.LATO);
        assertThat(letta.getHeight()).isEqualTo(FotoProfiloOpt.LATO);
    }

    @Test
    @DisplayName("Un PNG con trasparenza resta PNG; un'immagine piccola non si ingrandisce")
    void pngTrasparentePiccolo() throws IOException {
        var foto = FotoProfiloOpt.normalizza(immagine(80, 120, true, "png"));

        assertThat(foto.tipoMime()).isEqualTo("image/png");
        BufferedImage letta = ImageIO.read(new ByteArrayInputStream(foto.contenuto()));
        assertThat(letta.getWidth()).isEqualTo(80);
        assertThat(letta.getColorModel().hasAlpha()).isTrue();
    }

    @Test
    @DisplayName("File vuoti, troppo grandi, di altro tipo o rovinati sono rifiutati sul campo foto")
    void fileRifiutati() throws IOException {
        assertThatThrownBy(() -> FotoProfiloOpt.normalizza(new byte[0]))
                .isInstanceOf(SedeOptNonValidaException.class).hasMessage("Scegli un'immagine");
        assertThatThrownBy(() -> FotoProfiloOpt.normalizza(new byte[FotoProfiloOpt.MASSIMO_BYTE + 1]))
                .hasMessage("L'immagine supera i 2 MB");
        assertThatThrownBy(() -> FotoProfiloOpt.normalizza("GIF89a".getBytes()))
                .hasMessage("Usa un'immagine PNG o JPEG");
        byte[] png = immagine(50, 50, false, "png");
        byte[] rovinato = java.util.Arrays.copyOf(png, 40);
        assertThatThrownBy(() -> FotoProfiloOpt.normalizza(rovinato))
                .isInstanceOf(SedeOptNonValidaException.class)
                .satisfies(e -> assertThat(((SedeOptNonValidaException) e).campo()).isEqualTo(FotoProfiloOpt.CAMPO));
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

    private static byte[] immagine(int larghezza, int altezza, boolean trasparente, String formato) throws IOException {
        var immagine = new BufferedImage(larghezza, altezza, trasparente ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < larghezza; x++) {
            for (int y = 0; y < altezza; y++) {
                immagine.setRGB(x, y, (trasparente && x < 5 ? 0x00 : 0xFF) << 24 | (x * 7 % 255) << 16 | (y * 3 % 255) << 8);
            }
        }
        var uscita = new ByteArrayOutputStream();
        ImageIO.write(immagine, formato, uscita);
        return uscita.toByteArray();
    }
}
