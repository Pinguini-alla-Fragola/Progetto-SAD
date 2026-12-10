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
 * contenuto estraneo all'immagine, e la mappa scarica pochi kilobyte per icona. Prima di scartarlo si applica
 * l'orientamento EXIF di un JPEG, come fanno browser e telefoni: la foto resta dritta come la si vede (#492).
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
        // Le otto trasformazioni EXIF portano il quadrato centrale sul quadrato centrale: si applicano dopo il ritaglio,
        // sui pochi pixel del risultato.
        BufferedImage quadrato = orienta(ritagliaERidimensiona(originale, trasparente),
                "jpeg".equals(formato) ? orientamentoExif(contenuto) : 1);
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

    /**
     * Ruota o specchia il quadrato come chiede l'orientamento EXIF.
     *
     * @param quadrato immagine quadrata
     * @param orientamento valore EXIF da 1 a 8; 1, come ogni valore sconosciuto, la lascia com'è
     * @return il quadrato orientato
     */
    static BufferedImage orienta(BufferedImage quadrato, int orientamento) {
        if (orientamento < 2 || orientamento > 8) {
            return quadrato;
        }
        int n = quadrato.getWidth();
        var risultato = new BufferedImage(n, n, quadrato.getType());
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int origineX = switch (orientamento) {
                    case 2, 3 -> n - 1 - x;
                    case 4 -> x;
                    case 5, 6 -> y;
                    default -> n - 1 - y;
                };
                int origineY = switch (orientamento) {
                    case 2 -> y;
                    case 3, 4 -> n - 1 - y;
                    case 5, 8 -> x;
                    default -> n - 1 - x;
                };
                risultato.setRGB(x, y, quadrato.getRGB(origineX, origineY));
            }
        }
        return risultato;
    }

    /**
     * Orientamento EXIF di un JPEG: il tag 0x0112 della prima directory del segmento APP1 «Exif», prima dei dati
     * dell'immagine.
     *
     * @param jpeg file JPEG
     * @return il valore da 1 a 8, oppure 1 se manca o non si legge
     */
    static int orientamentoExif(byte[] jpeg) {
        int posizione = 2;
        while (posizione + 4 <= jpeg.length && (jpeg[posizione] & 0xFF) == 0xFF) {
            int marcatore = jpeg[posizione + 1] & 0xFF;
            if (marcatore == 0xFF) {
                posizione++;
                continue;
            }
            if (marcatore == 0xDA || marcatore == 0xD9) {
                return 1;
            }
            int lunghezza = intero(jpeg, posizione + 2, 2, true);
            if (lunghezza < 2 || posizione + 2 + lunghezza > jpeg.length) {
                return 1;
            }
            if (marcatore == 0xE1) {
                int trovato = orientamentoDaApp1(jpeg, posizione + 4, posizione + 2 + lunghezza);
                if (trovato > 0) {
                    return trovato;
                }
            }
            posizione += 2 + lunghezza;
        }
        return 1;
    }

    /** @return l'orientamento dichiarato nel segmento, oppure 0 se il segmento non è EXIF o non lo dichiara */
    private static int orientamentoDaApp1(byte[] dati, int inizio, int fine) {
        byte[] intestazione = {'E', 'x', 'i', 'f', 0, 0};
        if (fine - inizio < 14 || !Arrays.equals(dati, inizio, inizio + 6, intestazione, 0, 6)) {
            return 0;
        }
        int tiff = inizio + 6;
        boolean grandeFinale;
        if (dati[tiff] == 'M' && dati[tiff + 1] == 'M') {
            grandeFinale = true;
        } else if (dati[tiff] == 'I' && dati[tiff + 1] == 'I') {
            grandeFinale = false;
        } else {
            return 0;
        }
        if (intero(dati, tiff + 2, 2, grandeFinale) != 42) {
            return 0;
        }
        long directory = tiff + (long) intero(dati, tiff + 4, 4, grandeFinale);
        if (directory < tiff + 8L || directory + 2 > fine) {
            return 0;
        }
        int voci = intero(dati, (int) directory, 2, grandeFinale);
        for (int voce = 0; voce < voci; voce++) {
            long posizione = directory + 2 + 12L * voce;
            if (posizione + 12 > fine) {
                return 0;
            }
            int inizioVoce = (int) posizione;
            if (intero(dati, inizioVoce, 2, grandeFinale) == 0x0112) {
                // Tipo SHORT (3): il valore sta nei primi due byte del campo valore.
                int valore = intero(dati, inizioVoce + 8, 2, grandeFinale);
                return intero(dati, inizioVoce + 2, 2, grandeFinale) == 3 && valore >= 1 && valore <= 8 ? valore : 0;
            }
        }
        return 0;
    }

    /** Intero senza segno di 2 o 4 byte; 4 byte oltre {@code Integer.MAX_VALUE} valgono -1. */
    private static int intero(byte[] dati, int posizione, int byteDaLeggere, boolean grandeFinale) {
        long valore = 0;
        for (int i = 0; i < byteDaLeggere; i++) {
            int indice = grandeFinale ? posizione + i : posizione + byteDaLeggere - 1 - i;
            valore = (valore << 8) | (dati[indice] & 0xFF);
        }
        return valore > Integer.MAX_VALUE ? -1 : (int) valore;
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
