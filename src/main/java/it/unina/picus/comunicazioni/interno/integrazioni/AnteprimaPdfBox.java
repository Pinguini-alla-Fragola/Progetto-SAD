package it.unina.picus.comunicazioni.interno.integrazioni;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import it.unina.picus.comunicazioni.interno.dominio.AnteprimaNonDisponibileException;
import it.unina.picus.comunicazioni.interno.dominio.AnteprimaPdf;
import it.unina.picus.comunicazioni.interno.dominio.ImmaginePagina;
import it.unina.picus.comunicazioni.interno.dominio.PaginePdf;

/**
 * Disegna con Apache PDFBox le pagine di un PDF allegato, una alla volta, quando l'anteprima le chiede. PDFBox legge
 * il documento e lo disegna: non esegue il codice che un PDF può contenere e non apre collegamenti.
 *
 * <p>Il lavoro resta limitato anche con un documento costruito apposta: l'allegato pesa già al massimo pochi MB, la
 * cache dei flussi del documento ha un tetto, le immagini contenute si leggono ridotte quando basta, e ogni pagina
 * diventa un'immagine di al più {@value #LARGHEZZA_MASSIMA}×{@value #ALTEZZA_MASSIMA} pixel. Le pagine si
 * disegnano al massimo {@value #IN_PREPARAZIONE} alla volta: le altre richieste aspettano il loro turno per qualche
 * secondo, poi ricevono l'anteprima non disponibile, così l'anteprima non toglie il processore al resto di
 * PICUS.</p>
 */
@Component
class AnteprimaPdfBox implements AnteprimaPdf {

    /** 144 punti per pollice, il doppio della stampa: il testo resta nitido anche sugli schermi ad alta densità. */
    static final float SCALA_MASSIMA = 2f;
    /** Un foglio più grande di un A4 si riduce fino a starci, invece di occupare decine di MB. */
    static final int LARGHEZZA_MASSIMA = 1600;
    static final int ALTEZZA_MASSIMA = 2400;
    /** Pagine disegnate insieme: il disegno occupa il processore e, finché dura, tiene l'immagine in memoria. */
    static final int IN_PREPARAZIONE = 2;
    /** Attesa massima del turno, prima di rispondere che l'anteprima non è disponibile. */
    static final Duration ATTESA_TURNO = Duration.ofSeconds(10);
    /**
     * Oltre questa dimensione il PNG è quasi sempre una scansione o una fotografia, che in JPEG pesa molto meno; le
     * pagine di testo restano in PNG, più nitide.
     */
    static final int PNG_MASSIMO_BYTE = 512 * 1024;
    private static final float QUALITA_JPEG = .85f;
    /** Lo stesso tetto della verifica all'invio ({@link VerificaStrutturaPdfBox}): tutto in memoria, mai su disco. */
    private static final long CACHE_FLUSSI_PDF_BYTE = 32L * 1024 * 1024;

    static final String MESSAGGIO_OCCUPATO = "Anteprima non disponibile in questo momento: riprova tra poco";
    static final String MESSAGGIO_NON_RIUSCITA = "Anteprima non disponibile per questo file: puoi scaricarlo";

    private final Semaphore turni;
    private final Duration attesaTurno;

    @Autowired
    AnteprimaPdfBox() {
        this(new Semaphore(IN_PREPARAZIONE, true), ATTESA_TURNO);
    }

    /**
     * Crea l'anteprima con turni e attesa scelti da chi la usa.
     *
     * @param turni posti per disegnare insieme
     * @param attesaTurno attesa massima di un posto libero
     */
    AnteprimaPdfBox(Semaphore turni, Duration attesaTurno) {
        this.turni = turni;
        this.attesaTurno = attesaTurno;
    }

    @Override
    public PaginePdf pagine(Supplier<byte[]> pdf) {
        return conTurno(pdf, contenuto -> {
            try (PDDocument documento = apri(contenuto)) {
                List<PaginePdf.Dimensioni> dimensioni = new ArrayList<>();
                Iterator<PDPage> pagine = documento.getPages().iterator();
                while (pagine.hasNext() && dimensioni.size() < MASSIMO_PAGINE) {
                    dimensioni.add(dimensioni(pagine.next()));
                }
                // Il numero dichiarato dal documento può essere sbagliato: le pagine trovate contano comunque.
                return new PaginePdf(Math.max(documento.getNumberOfPages(), dimensioni.size()), dimensioni);
            }
        });
    }

    @Override
    public Optional<ImmaginePagina> pagina(Supplier<byte[]> pdf, int numero) {
        if (numero < 1 || numero > MASSIMO_PAGINE) {
            return Optional.empty();
        }
        return conTurno(pdf, contenuto -> {
            try (PDDocument documento = apri(contenuto)) {
                Optional<PDPage> trovata = cerca(documento, numero);
                if (trovata.isEmpty()) {
                    return Optional.empty();
                }
                // Il renderer cerca per indice. Con conteggi intermedi incoerenti può arrivare a un altro foglio.
                PDPage effettiva = documento.getPage(numero - 1);
                if (effettiva.getCOSObject() != trovata.get().getCOSObject()) {
                    throw new IOException("Indice delle pagine incoerente");
                }
                PDFRenderer disegno = new PDFRenderer(documento);
                // Una fotografia grande dentro la pagina si legge già ridotta alla dimensione dell'immagine finale.
                disegno.setSubsamplingAllowed(true);
                BufferedImage immagine = disegno.renderImage(numero - 1, scala(effettiva), ImageType.RGB);
                return Optional.of(codifica(immagine));
            }
        });
    }

    /** {@return la pagina con quel numero, cercata tra quelle che il documento ha davvero, come fa {@link #pagine}} */
    private static Optional<PDPage> cerca(PDDocument documento, int numero) {
        Iterator<PDPage> pagine = documento.getPages().iterator();
        for (int letta = 1; pagine.hasNext(); letta++) {
            PDPage pagina = pagine.next();
            if (letta == numero) {
                return Optional.of(pagina);
            }
        }
        return Optional.empty();
    }

    /**
     * {@return scala del disegno: {@value #SCALA_MASSIMA}, ridotta quanto basta perché la pagina, girata come la si
     * legge, stia in {@value #LARGHEZZA_MASSIMA}×{@value #ALTEZZA_MASSIMA} pixel}
     */
    static float scala(PDPage pagina) {
        PDRectangle ritaglio = pagina.getCropBox();
        boolean girata = girata(pagina);
        float larghezza = girata ? ritaglio.getHeight() : ritaglio.getWidth();
        float altezza = girata ? ritaglio.getWidth() : ritaglio.getHeight();
        return Math.min(SCALA_MASSIMA, Math.min(LARGHEZZA_MASSIMA / larghezza, ALTEZZA_MASSIMA / altezza));
    }

    /** Le dimensioni calcolate come le calcola PDFBox per l'immagine della pagina, comprese le pagine girate. */
    static PaginePdf.Dimensioni dimensioni(PDPage pagina) {
        PDRectangle ritaglio = pagina.getCropBox();
        float scala = scala(pagina);
        int larghezza = (int) Math.max(Math.floor(ritaglio.getWidth() * scala), 1);
        int altezza = (int) Math.max(Math.floor(ritaglio.getHeight() * scala), 1);
        return girata(pagina) ? new PaginePdf.Dimensioni(altezza, larghezza)
                : new PaginePdf.Dimensioni(larghezza, altezza);
    }

    /** {@return se la pagina si legge girata di 90 o 270 gradi, con larghezza e altezza scambiate} */
    private static boolean girata(PDPage pagina) {
        int rotazione = pagina.getRotation();
        return rotazione == 90 || rotazione == 270;
    }

    private static PDDocument apri(byte[] pdf) throws IOException {
        return Loader.loadPDF(pdf, "", null, null,
                MemoryUsageSetting.setupMainMemoryOnly(CACHE_FLUSSI_PDF_BYTE).streamCache);
    }

    /** PNG per le pagine di testo; JPEG se il PNG viene troppo pesante, come per una scansione. */
    static ImmaginePagina codifica(BufferedImage immagine) throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(immagine, "png", png);
        if (png.size() <= PNG_MASSIMO_BYTE) {
            return new ImmaginePagina("image/png", png.toByteArray());
        }
        return new ImmaginePagina("image/jpeg", jpeg(immagine));
    }

    private static byte[] jpeg(BufferedImage immagine) throws IOException {
        ImageWriter scrittore = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam parametri = scrittore.getDefaultWriteParam();
        parametri.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        parametri.setCompressionQuality(QUALITA_JPEG);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        try (ImageOutputStream uscita = ImageIO.createImageOutputStream(jpeg)) {
            scrittore.setOutput(uscita);
            scrittore.write(null, new IIOImage(immagine, null, null), parametri);
        } finally {
            scrittore.dispose();
        }
        return jpeg.toByteArray();
    }

    /**
     * Esegue il lavoro quando c'è un posto libero. Un documento che non si apre o non si disegna, per qualunque
     * motivo, dà l'anteprima non disponibile: il file resta da scaricare.
     */
    private <T> T conTurno(Supplier<byte[]> pdf, Lavoro<T> lavoro) {
        boolean preso;
        try {
            preso = turni.tryAcquire(attesaTurno.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AnteprimaNonDisponibileException(MESSAGGIO_OCCUPATO, e);
        }
        if (!preso) {
            throw new AnteprimaNonDisponibileException(MESSAGGIO_OCCUPATO, null);
        }
        try {
            return prepara(pdf.get(), lavoro);
        } finally {
            turni.release();
        }
    }

    /** Solo gli errori di elaborazione del documento diventano errori di anteprima. */
    private static <T> T prepara(byte[] pdf, Lavoro<T> lavoro) {
        try {
            return lavoro.esegui(pdf);
        } catch (IOException | RuntimeException e) {
            throw new AnteprimaNonDisponibileException(MESSAGGIO_NON_RIUSCITA, e);
        }
    }

    /** Lavoro su un documento, che può fallire leggendolo. */
    @FunctionalInterface
    private interface Lavoro<T> {
        T esegui(byte[] pdf) throws IOException;
    }
}
