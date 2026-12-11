package it.unina.picus.utenze.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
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
 * Orientamento EXIF della foto profilo (#492): la foto salvata è dritta come la mostrano browser e telefoni.
 * L'originale è largo 480 e alto 320, rosso nella metà sinistra e blu nella destra.
 */
@Tag("issue-492")
@Tag("unit")
@DisplayName("Foto profilo dell'OPT: orientamento EXIF")
class FotoOrientamentoExifTest {

    private static final int ROSSO = 0xFF0000;
    private static final int BLU = 0x0000FF;
    private static final int LARGHEZZA = 480;
    private static final int ALTEZZA = 320;
    /** Un valore che l'EXIF non prevede: gli orientamenti vanno da 1 a 8. */
    private static final int ORIENTAMENTO_SCONOSCIUTO = 9;
    // a b
    // c d
    private static final int A = 1;
    private static final int B = 2;
    private static final int C = 3;
    private static final int D = 4;

    /** Il JPEG originale si codifica una volta sola: i test lo leggono senza modificarlo. */
    private static final byte[] BANDE_ROSSA_E_BLU = bandeRossaEBlu();

    @ParameterizedTest(name = "orientamento 6, byte {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("Con l'orientamento 6 la foto ruota di 90 gradi in senso orario: il rosso va in alto")
    void ruotaInSensoOrario(boolean motorola) throws IOException {
        BufferedImage foto = salvata(conOrientamento(BANDE_ROSSA_E_BLU, 6, motorola));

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
        BufferedImage foto = salvata(conOrientamento(BANDE_ROSSA_E_BLU, orientamento, true));

        assertThat(colore(foto, 170, 20)).isEqualTo(rgb(altoDestra));
        assertThat(colore(foto, 20, 20)).isEqualTo(rgb(altoSinistra));
        assertThat(colore(foto, 20, 170)).isEqualTo(rgb(bassoSinistra));
        assertThat(colore(foto, 170, 170)).isEqualTo(rgb(bassoDestra));
    }

    @Test
    @DisplayName("Senza EXIF la foto resta com'è, e i metadati non arrivano nel file salvato")
    void senzaExif() throws IOException {
        byte[] originale = conOrientamento(BANDE_ROSSA_E_BLU, 6, true);
        byte[] salvata = FotoProfiloOpt.normalizza(originale).contenuto();

        assertThat(FotoProfiloOpt.orientamentoExif(salvata)).isEqualTo(1);
        assertThat(new String(salvata, StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
        BufferedImage foto = salvata(BANDE_ROSSA_E_BLU);
        assertThat(colore(foto, 20, 96)).isEqualTo(ROSSO);
        assertThat(colore(foto, 170, 96)).isEqualTo(BLU);
    }

    @ParameterizedTest(name = "orientamento {0}")
    @CsvSource({
        "1, 1, 2, 3, 4", "2, 2, 1, 4, 3", "3, 4, 3, 2, 1", "4, 3, 4, 1, 2",
        "5, 1, 3, 2, 4", "6, 3, 1, 4, 2", "7, 4, 2, 3, 1", "8, 2, 4, 1, 3"
    })
    @DisplayName("Le otto trasformazioni EXIF su un quadrato di due pixel per lato: a=1, b=2, c=3, d=4")
    void ottoTrasformazioni(int orientamento, int altoSinistra, int altoDestra, int bassoSinistra,
            int bassoDestra) {
        BufferedImage risultato = FotoProfiloOpt.orienta(quadrato(A, B, C, D), orientamento);

        assertThat(pixel(risultato)).containsExactly(altoSinistra, altoDestra, bassoSinistra, bassoDestra);
    }

    @ParameterizedTest(name = "primi {0} byte")
    @ValueSource(ints = {4, 8, 12, 20, 30, 37})
    @DisplayName("Un segmento EXIF troncato vale come nessun orientamento")
    void exifTroncato(int taglio) {
        byte[] troncato = Arrays.copyOf(conOrientamento(BANDE_ROSSA_E_BLU, 6, true), taglio);

        assertThat(FotoProfiloOpt.orientamentoExif(troncato)).isEqualTo(1);
    }

    @Test
    @DisplayName("Un orientamento EXIF fuori dai valori previsti vale come nessun orientamento")
    void exifConValoreSconosciuto() {
        byte[] valoreSconosciuto = conOrientamento(BANDE_ROSSA_E_BLU, ORIENTAMENTO_SCONOSCIUTO, true);

        assertThat(FotoProfiloOpt.orientamentoExif(valoreSconosciuto)).isEqualTo(1);
    }

    private static BufferedImage salvata(byte[] jpeg) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(FotoProfiloOpt.normalizza(jpeg).contenuto()));
    }

    private static byte[] bandeRossaEBlu() {
        var immagine = new BufferedImage(LARGHEZZA, ALTEZZA, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < LARGHEZZA; x++) {
            for (int y = 0; y < ALTEZZA; y++) {
                immagine.setRGB(x, y, x < LARGHEZZA / 2 ? ROSSO : BLU);
            }
        }
        var uscita = new ByteArrayOutputStream();
        try {
            ImageIO.write(immagine, "jpeg", uscita);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
