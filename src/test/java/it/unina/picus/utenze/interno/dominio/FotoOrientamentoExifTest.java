package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Orientamento EXIF della foto profilo (#492): la foto salvata è dritta come la mostrano browser e telefoni. L'originale
 * è largo 480 e alto 320, rosso nella metà sinistra e blu nella destra.
 */
@Tag("unit")
@Tag("issue-492")
@DisplayName("Foto profilo dell'OPT: orientamento EXIF")
class FotoOrientamentoExifTest {

    private static final int ROSSO = 0xFF0000;
    private static final int BLU = 0x0000FF;

    @ParameterizedTest(name = "orientamento 6, byte {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("Con l'orientamento 6 la foto ruota di 90 gradi in senso orario: il rosso va in alto")
    void ruotaInSensoOrario(boolean motorola) throws IOException {
        BufferedImage foto = salvata(conOrientamento(bandeRossaEBlu(), 6, motorola));

        assertThat(colore(foto, 150, 20)).isEqualTo(ROSSO);
        assertThat(colore(foto, 40, 170)).isEqualTo(BLU);
    }

    @ParameterizedTest(name = "orientamento {0}")
    @CsvSource({
        "1, BLU, ROSSO, ROSSO, BLU",
        "3, ROSSO, BLU, BLU, ROSSO",
        "8, BLU, BLU, ROSSO, ROSSO"
    })
    @DisplayName("Gli altri orientamenti: nessuno, 180 gradi e 90 gradi in senso antiorario")
    void altriOrientamenti(int orientamento, String altoDestra, String altoSinistra, String bassoSinistra,
            String bassoDestra) throws IOException {
        BufferedImage foto = salvata(conOrientamento(bandeRossaEBlu(), orientamento, true));

        assertThat(colore(foto, 170, 20)).isEqualTo(rgb(altoDestra));
        assertThat(colore(foto, 20, 20)).isEqualTo(rgb(altoSinistra));
        assertThat(colore(foto, 20, 170)).isEqualTo(rgb(bassoSinistra));
        assertThat(colore(foto, 170, 170)).isEqualTo(rgb(bassoDestra));
    }

    @Test
    @DisplayName("Senza EXIF la foto resta com'è, e i metadati non arrivano nel file salvato")
    void senzaExif() throws IOException {
        byte[] originale = conOrientamento(bandeRossaEBlu(), 6, true);
        byte[] salvata = FotoProfiloOpt.normalizza(originale).contenuto();

        assertThat(FotoProfiloOpt.orientamentoExif(salvata)).isEqualTo(1);
        assertThat(new String(salvata, StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
        BufferedImage foto = salvata(bandeRossaEBlu());
        assertThat(colore(foto, 20, 96)).isEqualTo(ROSSO);
        assertThat(colore(foto, 170, 96)).isEqualTo(BLU);
    }

    @Test
    @DisplayName("Le otto trasformazioni EXIF su un quadrato di due pixel per lato")
    void ottoTrasformazioni() {
        // a b
        // c d
        int a = 1;
        int b = 2;
        int c = 3;
        int d = 4;
        int[][] attesi = {
            {a, b, c, d}, {b, a, d, c}, {d, c, b, a}, {c, d, a, b},
            {a, c, b, d}, {c, a, d, b}, {d, b, c, a}, {b, d, a, c}
        };
        for (int orientamento = 1; orientamento <= 8; orientamento++) {
            BufferedImage risultato = FotoProfiloOpt.orienta(quadrato(a, b, c, d), orientamento);
            assertThat(pixel(risultato)).as("orientamento %d", orientamento).containsExactly(attesi[orientamento - 1]);
        }
    }

    @Test
    @DisplayName("Un segmento EXIF rovinato o troncato vale come nessun orientamento")
    void exifRovinato() throws IOException {
        byte[] jpeg = conOrientamento(bandeRossaEBlu(), 6, true);
        for (int taglio : new int[] {4, 8, 12, 20, 30, 37}) {
            byte[] troncato = Arrays.copyOf(jpeg, taglio);
            assertThat(FotoProfiloOpt.orientamentoExif(troncato)).as("primi %d byte", taglio).isEqualTo(1);
        }
        byte[] valoreSconosciuto = conOrientamento(bandeRossaEBlu(), 9, true);
        assertThat(FotoProfiloOpt.orientamentoExif(valoreSconosciuto)).isEqualTo(1);
    }

    private static BufferedImage salvata(byte[] jpeg) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(FotoProfiloOpt.normalizza(jpeg).contenuto()));
    }

    private static byte[] bandeRossaEBlu() throws IOException {
        var immagine = new BufferedImage(480, 320, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 480; x++) {
            for (int y = 0; y < 320; y++) {
                immagine.setRGB(x, y, x < 240 ? ROSSO : BLU);
            }
        }
        var uscita = new ByteArrayOutputStream();
        ImageIO.write(immagine, "jpeg", uscita);
        return uscita.toByteArray();
    }

    /** Il JPEG con un segmento APP1 «Exif» subito dopo l'inizio, con il solo tag dell'orientamento. */
    private static byte[] conOrientamento(byte[] jpeg, int orientamento, boolean motorola) {
        ByteBuffer tiff = ByteBuffer.allocate(26).order(motorola ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
        byte ordine = (byte) (motorola ? 'M' : 'I');
        tiff.put(ordine).put(ordine).putShort((short) 42).putInt(8);
        tiff.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1)
                .putShort((short) orientamento).putShort((short) 0).putInt(0);
        var segmento = new ByteArrayOutputStream();
        int lunghezza = 2 + 6 + tiff.capacity();
        segmento.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xE1, (byte) (lunghezza >> 8), (byte) lunghezza});
        segmento.writeBytes(new byte[] {'E', 'x', 'i', 'f', 0, 0});
        segmento.writeBytes(tiff.array());
        var risultato = new ByteArrayOutputStream();
        risultato.write(jpeg, 0, 2);
        risultato.writeBytes(segmento.toByteArray());
        risultato.write(jpeg, 2, jpeg.length - 2);
        return risultato.toByteArray();
    }

    private static BufferedImage quadrato(int a, int b, int c, int d) {
        var immagine = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        immagine.setRGB(0, 0, a);
        immagine.setRGB(1, 0, b);
        immagine.setRGB(0, 1, c);
        immagine.setRGB(1, 1, d);
        return immagine;
    }

    private static int[] pixel(BufferedImage immagine) {
        return new int[] {
            immagine.getRGB(0, 0) & 0xFFFFFF, immagine.getRGB(1, 0) & 0xFFFFFF,
            immagine.getRGB(0, 1) & 0xFFFFFF, immagine.getRGB(1, 1) & 0xFFFFFF
        };
    }

    /** Il colore puro più vicino: la compressione JPEG sposta di poco i valori. */
    private static int colore(BufferedImage immagine, int x, int y) {
        var colore = new Color(immagine.getRGB(x, y));
        if (colore.getRed() > 180 && colore.getBlue() < 80) {
            return ROSSO;
        }
        if (colore.getBlue() > 180 && colore.getRed() < 80) {
            return BLU;
        }
        return colore.getRGB() & 0xFFFFFF;
    }

    private static int rgb(String nome) {
        return "ROSSO".equals(nome) ? ROSSO : BLU;
    }
}
