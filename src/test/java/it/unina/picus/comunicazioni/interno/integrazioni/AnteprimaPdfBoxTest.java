package it.unina.picus.comunicazioni.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Semaphore;

import javax.imageio.ImageIO;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.comunicazioni.interno.dominio.AnteprimaNonDisponibileException;
import it.unina.picus.comunicazioni.interno.dominio.AnteprimaPdf;
import it.unina.picus.comunicazioni.interno.dominio.ImmaginePagina;
import it.unina.picus.comunicazioni.interno.dominio.PaginePdf;

/*
Anteprima dei PDF allegati: le pagine diventano immagini con le dimensioni annunciate, girate come si leggono e mai
oltre il tetto in pixel; le pagine oltre l'anteprima o inesistenti non si disegnano; un documento rovinato o un server
già occupato danno l'anteprima non disponibile, e il turno occupato si libera comunque.
*/
@Tag("unit")
@DisplayName("Anteprima dei PDF allegati con PDFBox")
class AnteprimaPdfBoxTest {

    private static final PDRectangle A4_ORIZZONTALE = new PDRectangle(PDRectangle.A4.getHeight(),
            PDRectangle.A4.getWidth());

    private final AnteprimaPdfBox anteprima = new AnteprimaPdfBox();

    @Test
    @DisplayName("Dimensioni annunciate = immagini: A4 al doppio, A4 orizzontale, pagina girata, A0 ridotto")
    void dimensioniComeLeImmagini() throws IOException {
        byte[] pdf = pdf(List.of(pagina(PDRectangle.A4, 0), pagina(A4_ORIZZONTALE, 0), pagina(PDRectangle.A4, 90),
                pagina(PDRectangle.A0, 0)));

        PaginePdf pagine = anteprima.pagine(() -> pdf);

        assertThat(pagine.totale()).isEqualTo(4);
        assertThat(pagine.pagine()).containsExactly(
                new PaginePdf.Dimensioni(1190, 1683),
                new PaginePdf.Dimensioni(1600, 1131),
                new PaginePdf.Dimensioni(1600, 1131),
                new PaginePdf.Dimensioni(1600, 2262));
        for (int numero = 1; numero <= 4; numero++) {
            BufferedImage immagine = leggi(anteprima.pagina(() -> pdf, numero).orElseThrow());
            PaginePdf.Dimensioni attese = pagine.pagine().get(numero - 1);
            assertThat(immagine.getWidth()).as("larghezza della pagina %d", numero).isEqualTo(attese.larghezza());
            assertThat(immagine.getHeight()).as("altezza della pagina %d", numero).isEqualTo(attese.altezza());
            assertThat(immagine.getWidth()).isLessThanOrEqualTo(AnteprimaPdfBox.LARGHEZZA_MASSIMA);
            assertThat(immagine.getHeight()).isLessThanOrEqualTo(AnteprimaPdfBox.ALTEZZA_MASSIMA);
        }
    }

    @Test
    @DisplayName("Una pagina disegnata è bianca dove il PDF è vuoto e ha il contenuto dove il PDF lo mette")
    void disegnaIlContenuto() throws IOException {
        byte[] pdf;
        try (PDDocument documento = new PDDocument(); ByteArrayOutputStream uscita = new ByteArrayOutputStream()) {
            PDPage pagina = new PDPage(PDRectangle.A4);
            documento.addPage(pagina);
            try (PDPageContentStream contenuto = new PDPageContentStream(documento, pagina)) {
                contenuto.setNonStrokingColor(Color.RED);
                contenuto.addRect(0, PDRectangle.A4.getHeight() - 100, 100, 100);
                contenuto.fill();
            }
            documento.save(uscita);
            pdf = uscita.toByteArray();
        }

        ImmaginePagina pagina = anteprima.pagina(() -> pdf, 1).orElseThrow();
        BufferedImage immagine = leggi(pagina);

        assertThat(pagina.tipoMime()).isEqualTo("image/png");
        assertThat(new Color(immagine.getRGB(50, 50))).as("quadrato rosso in alto a sinistra").isEqualTo(Color.RED);
        assertThat(new Color(immagine.getRGB(600, 900))).as("resto della pagina bianco").isEqualTo(Color.WHITE);
    }

    @Test
    @DisplayName("Una pagina pesante, come una scansione, arriva in JPEG")
    void scansioneInJpeg() throws IOException {
        BufferedImage rumore = new BufferedImage(1240, 1754, BufferedImage.TYPE_INT_RGB);
        Random caso = new Random(7);
        for (int y = 0; y < rumore.getHeight(); y++) {
            for (int x = 0; x < rumore.getWidth(); x++) {
                rumore.setRGB(x, y, caso.nextInt(0x1000000));
            }
        }
        byte[] pdf;
        try (PDDocument documento = new PDDocument(); ByteArrayOutputStream uscita = new ByteArrayOutputStream()) {
            PDPage pagina = new PDPage(PDRectangle.A4);
            documento.addPage(pagina);
            PDImageXObject scansione = LosslessFactory.createFromImage(documento, rumore);
            try (PDPageContentStream contenuto = new PDPageContentStream(documento, pagina)) {
                contenuto.drawImage(scansione, 0, 0, PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight());
            }
            documento.save(uscita);
            pdf = uscita.toByteArray();
        }

        ImmaginePagina pagina = anteprima.pagina(() -> pdf, 1).orElseThrow();

        assertThat(pagina.tipoMime()).isEqualTo("image/jpeg");
        assertThat(leggi(pagina).getWidth()).isEqualTo(1190);
    }

    @ParameterizedTest(name = "pagina {0}")
    @ValueSource(ints = {-1, 0, 3, AnteprimaPdf.MASSIMO_PAGINE + 1})
    @DisplayName("Una pagina che non c'è non si disegna")
    void paginaInesistente(int numero) throws IOException {
        byte[] pdf = pdf(List.of(pagina(PDRectangle.A4, 0), pagina(PDRectangle.A4, 0)));

        assertThat(anteprima.pagina(() -> pdf, numero)).isEmpty();
    }

    @Test
    @DisplayName("Un documento lungo annuncia tutte le pagine ma ne mostra al massimo " + AnteprimaPdf.MASSIMO_PAGINE)
    void documentoLungo() throws IOException {
        int totale = AnteprimaPdf.MASSIMO_PAGINE + 5;
        byte[] pdf = pdf(java.util.Collections.nCopies(totale, pagina(PDRectangle.A4, 0)));

        PaginePdf pagine = anteprima.pagine(() -> pdf);

        assertThat(pagine.totale()).isEqualTo(totale);
        assertThat(pagine.pagine()).hasSize(AnteprimaPdf.MASSIMO_PAGINE);
        assertThat(anteprima.pagina(() -> pdf, AnteprimaPdf.MASSIMO_PAGINE)).isPresent();
        assertThat(anteprima.pagina(() -> pdf, AnteprimaPdf.MASSIMO_PAGINE + 1)).isEmpty();
    }

    @Test
    @DisplayName("Un documento rovinato dà l'anteprima non disponibile e libera il turno")
    void documentoRovinato() throws IOException {
        Semaphore turni = new Semaphore(1);
        AnteprimaPdfBox unaAllaVolta = new AnteprimaPdfBox(turni, Duration.ZERO);
        byte[] valido = pdf(List.of(pagina(PDRectangle.A4, 0)));
        byte[] rovinato = Arrays.copyOf(valido, valido.length / 3);

        assertThatThrownBy(() -> unaAllaVolta.pagine(() -> rovinato))
                .isInstanceOf(AnteprimaNonDisponibileException.class)
                .hasMessage(AnteprimaPdfBox.MESSAGGIO_NON_RIUSCITA);
        assertThatThrownBy(() -> unaAllaVolta.pagina(() -> rovinato, 1))
                .isInstanceOf(AnteprimaNonDisponibileException.class);
        assertThat(turni.availablePermits()).as("turno restituito dopo l'errore").isEqualTo(1);
        assertThat(unaAllaVolta.pagine(() -> valido).totale()).isEqualTo(1);
    }

    @Test
    @DisplayName("Con tutti i turni occupati l'anteprima non è disponibile, senza aprire il documento")
    void turniOccupati() throws IOException {
        Semaphore turni = new Semaphore(1);
        AnteprimaPdfBox occupata = new AnteprimaPdfBox(turni, Duration.ofMillis(20));
        byte[] pdf = pdf(List.of(pagina(PDRectangle.A4, 0)));
        turni.acquireUninterruptibly();

        assertThatThrownBy(() -> occupata.pagina(() -> { throw new AssertionError("Lettura prima del turno"); }, 1))
                .isInstanceOf(AnteprimaNonDisponibileException.class)
                .hasMessage(AnteprimaPdfBox.MESSAGGIO_OCCUPATO);
        assertThatThrownBy(() -> occupata.pagine(() -> pdf))
                .isInstanceOf(AnteprimaNonDisponibileException.class)
                .hasMessage(AnteprimaPdfBox.MESSAGGIO_OCCUPATO);

        turni.release();
        assertThat(occupata.pagina(() -> pdf, 1)).isPresent();
        assertThat(turni.availablePermits()).isEqualTo(1);
    }

    @Test
    @DisplayName("Un'attesa interrotta dà l'anteprima non disponibile e lascia il segnale di interruzione")
    void attesaInterrotta() throws IOException {
        Semaphore turni = new Semaphore(0);
        AnteprimaPdfBox occupata = new AnteprimaPdfBox(turni, Duration.ofSeconds(5));
        byte[] pdf = pdf(List.of(pagina(PDRectangle.A4, 0)));
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> occupata.pagine(() -> pdf))
                    .isInstanceOf(AnteprimaNonDisponibileException.class)
                    .hasMessage(AnteprimaPdfBox.MESSAGGIO_OCCUPATO);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("Se indice e iteratore individuano fogli diversi il disegno viene rifiutato")
    void indiceIncoerente() throws IOException {
        var uscita = new ByteArrayOutputStream();
        try (var documento = new PDDocument()) {
            var radice = documento.getPages().getCOSObject();
            var figli = new COSArray();
            figli.add(ramo(radice, 0, PDRectangle.A5));
            figli.add(ramo(radice, 1, PDRectangle.A4));
            radice.setItem(COSName.KIDS, figli);
            radice.setInt(COSName.COUNT, 2);
            documento.save(uscita);
        }
        assertThatThrownBy(() -> anteprima.pagina(uscita::toByteArray, 1))
                .isInstanceOf(AnteprimaNonDisponibileException.class).hasRootCauseMessage("Indice delle pagine incoerente");
    }

    private static COSDictionary ramo(COSDictionary radice, int conteggio, PDRectangle formato) {
        var ramo = new COSDictionary();
        ramo.setItem(COSName.TYPE, COSName.PAGES);
        ramo.setItem(COSName.PARENT, radice);
        ramo.setInt(COSName.COUNT, conteggio);
        var pagina = new PDPage(formato);
        pagina.getCOSObject().setItem(COSName.PARENT, ramo);
        var figli = new COSArray();
        figli.add(pagina);
        ramo.setItem(COSName.KIDS, figli);
        return ramo;
    }

    private record Pagina(PDRectangle formato, int rotazione) {}

    private static Pagina pagina(PDRectangle formato, int rotazione) {
        return new Pagina(formato, rotazione);
    }

    private static byte[] pdf(List<Pagina> pagine) throws IOException {
        try (PDDocument documento = new PDDocument(); ByteArrayOutputStream uscita = new ByteArrayOutputStream()) {
            for (Pagina pagina : pagine) {
                PDPage nuova = new PDPage(pagina.formato());
                nuova.setRotation(pagina.rotazione());
                documento.addPage(nuova);
            }
            documento.save(uscita);
            return uscita.toByteArray();
        }
    }

    private static BufferedImage leggi(ImmaginePagina pagina) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(pagina.contenuto()));
    }
}
