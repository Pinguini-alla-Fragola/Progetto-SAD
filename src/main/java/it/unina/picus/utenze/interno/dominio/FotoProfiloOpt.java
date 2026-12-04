package it.unina.picus.utenze.interno.dominio;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Objects;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import it.unina.picus.utenze.api.SedeOptNonValidaException;

/**
 * Foto profilo di un'OPT. Il file caricato non si salva mai così com'è: si decodifica, si ritaglia al centro in un
 * quadrato e si codifica di nuovo in piccolo. Così si scartano i metadati (posizione GPS compresa) e qualsiasi
 * contenuto estraneo all'immagine, e la mappa scarica pochi kilobyte per icona.
 */
public final class FotoProfiloOpt {

    /** Nome del campo del modulo, usato anche negli errori. */
    public static final String CAMPO = "foto";
    /** Dimensione massima del file caricato. */
    public static final int MASSIMO_BYTE = 2 * 1024 * 1024;
    /** Messaggio per un'immagine oltre {@link #MASSIMO_BYTE}. */
    public static final String MESSAGGIO_TROPPO_GRANDE = "L'immagine supera i " + MASSIMO_BYTE / (1024 * 1024) + " MB";
    /** Lato del quadrato salvato, sufficiente per l'icona e per l'anteprima nel profilo. */
    static final int LATO = 192;
    /** Oltre questo numero di pixel il file è rifiutato prima di decodificarlo, contro le immagini "bomba". */
    static final long MASSIMO_PIXEL = 40_000_000L;
    private static final float QUALITA_JPEG = 0.85f;
    private static final byte[] FIRMA_PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] FIRMA_JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    private FotoProfiloOpt() {
    }

    /**
     * Immagine pronta da salvare.
     *
     * @param tipoMime {@code image/png} se l'originale ha parti trasparenti, altrimenti {@code image/jpeg}
     * @param contenuto byte dell'immagine ricodificata
     */
    public record Foto(String tipoMime, byte[] contenuto) {
        @Override
        public boolean equals(Object altro) {
            return altro instanceof Foto foto && Objects.equals(tipoMime, foto.tipoMime)
                    && Arrays.equals(contenuto, foto.contenuto);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tipoMime, Arrays.hashCode(contenuto));
        }

        @Override
        public String toString() {
            return "Foto[tipoMime=" + tipoMime + ", byte=" + (contenuto == null ? 0 : contenuto.length) + "]";
        }
    }

    /**
     * Controlla il file e lo trasforma nella foto da salvare.
     *
     * @param contenuto file caricato dall'OPT
     * @return foto quadrata di {@value #LATO} pixel per lato
     * @throws SedeOptNonValidaException se il file manca, è troppo grande o non è un'immagine PNG o JPEG integra
     */
    public static Foto normalizza(byte[] contenuto) {
        if (contenuto == null || contenuto.length == 0) {
            throw new SedeOptNonValidaException(CAMPO, "Scegli un'immagine");
        }
        if (contenuto.length > MASSIMO_BYTE) {
            throw new SedeOptNonValidaException(CAMPO, MESSAGGIO_TROPPO_GRANDE);
        }
        String formato = iniziaCon(contenuto, FIRMA_PNG) ? "png" : iniziaCon(contenuto, FIRMA_JPEG) ? "jpeg" : null;
        if (formato == null) {
            throw new SedeOptNonValidaException(CAMPO, "Usa un'immagine PNG o JPEG");
        }
        BufferedImage originale = leggi(contenuto, formato);
        boolean trasparente = originale.getColorModel().hasAlpha();
        BufferedImage quadrato = ritagliaERidimensiona(originale, trasparente);
        return trasparente ? new Foto("image/png", scriviPng(quadrato)) : new Foto("image/jpeg", scriviJpeg(quadrato));
    }

    private static BufferedImage leggi(byte[] contenuto, String formato) {
        Iterator<ImageReader> lettori = ImageIO.getImageReadersByFormatName(formato);
        if (!lettori.hasNext()) {
            throw new SedeOptNonValidaException(CAMPO, "Usa un'immagine PNG o JPEG");
        }
        ImageReader lettore = lettori.next();
        try (ImageInputStream ingresso = new MemoryCacheImageInputStream(new ByteArrayInputStream(contenuto))) {
            lettore.setInput(ingresso, true, true);
            long larghezza = lettore.getWidth(0);
            long altezza = lettore.getHeight(0);
            if (larghezza <= 0 || altezza <= 0 || larghezza * altezza > MASSIMO_PIXEL) {
                throw new SedeOptNonValidaException(CAMPO, "L'immagine è troppo grande: usa al massimo 40 megapixel");
            }
            ImageReadParam parametri = lettore.getDefaultReadParam();
            // Si legge già ridotta, saltando pixel: basta che il lato corto resti almeno il doppio del lato finale.
            int passo = (int) Math.max(1, Math.min(larghezza, altezza) / (LATO * 2L));
            parametri.setSourceSubsampling(passo, passo, 0, 0);
            BufferedImage immagine = lettore.read(0, parametri);
            if (immagine == null) {
                throw new SedeOptNonValidaException(CAMPO, "L'immagine non si apre: prova con un altro file");
            }
            return immagine;
        } catch (IOException | RuntimeException e) {
            if (e instanceof SedeOptNonValidaException giaValida) {
                throw giaValida;
            }
            throw new SedeOptNonValidaException(CAMPO, "L'immagine non si apre: prova con un altro file");
        } finally {
            lettore.dispose();
        }
    }

    private static BufferedImage ritagliaERidimensiona(BufferedImage originale, boolean trasparente) {
        int lato = Math.min(originale.getWidth(), originale.getHeight());
        int x = (originale.getWidth() - lato) / 2;
        int y = (originale.getHeight() - lato) / 2;
        int finale = Math.min(LATO, lato);
        var risultato = new BufferedImage(finale, finale, trasparente ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D grafica = risultato.createGraphics();
        try {
            grafica.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            grafica.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            grafica.drawImage(originale, 0, 0, finale, finale, x, y, x + lato, y + lato, null);
        } finally {
            grafica.dispose();
        }
        return risultato;
    }

    private static byte[] scriviPng(BufferedImage immagine) {
        var uscita = new ByteArrayOutputStream();
        try {
            ImageIO.write(immagine, "png", uscita);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return uscita.toByteArray();
    }

    private static byte[] scriviJpeg(BufferedImage immagine) {
        ImageWriter scrittore = ImageIO.getImageWritersByFormatName("jpeg").next();
        var uscita = new ByteArrayOutputStream();
        try (var flusso = new MemoryCacheImageOutputStream(uscita)) {
            scrittore.setOutput(flusso);
            ImageWriteParam parametri = scrittore.getDefaultWriteParam();
            parametri.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            parametri.setCompressionQuality(QUALITA_JPEG);
            scrittore.write(null, new IIOImage(immagine, null, null), parametri);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            scrittore.dispose();
        }
        return uscita.toByteArray();
    }

    private static boolean iniziaCon(byte[] contenuto, byte[] firma) {
        return contenuto.length >= firma.length && Arrays.equals(contenuto, 0, firma.length, firma, 0, firma.length);
    }
}
