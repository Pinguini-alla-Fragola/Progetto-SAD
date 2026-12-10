package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Garantisce un solo scrittore sugli archivi: all'avvio prende il blocco esclusivo di un file {@code .lock} nella
 * cartella dello storico. Una seconda istanza sulla stessa cartella, per esempio durante un rilascio sovrapposto, non
 * parte e lo spiega, invece di sovrascrivere in silenzio i dati dell'altra. Il blocco si rilascia alla chiusura del
 * contesto o, se il processo termina, dal sistema operativo.
 */
final class BloccoArchivi implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(BloccoArchivi.class);
    static final String NOME = ".lock";

    private final FileChannel canale;
    private final FileLock blocco;

    private BloccoArchivi(FileChannel canale, FileLock blocco) {
        this.canale = canale;
        this.blocco = blocco;
    }

    static BloccoArchivi prendi(Path cartella) {
        Path file = cartella.toAbsolutePath().normalize().resolve(NOME);
        FileChannel canale = null;
        try {
            Files.createDirectories(file.getParent());
            canale = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock blocco = canale.tryLock();
            if (blocco == null) throw occupata(file, null);
            LOG.info("Archivi del servizio di stato in uso esclusivo: {}", file.getParent());
            return new BloccoArchivi(canale, blocco);
        } catch (OverlappingFileLockException e) {
            chiudi(canale);
            throw occupata(file, e);
        } catch (IOException e) {
            chiudi(canale);
            throw new UncheckedIOException("Impossibile bloccare gli archivi in " + file.getParent(), e);
        } catch (IllegalStateException e) {
            chiudi(canale);
            throw e;
        }
    }

    private static IllegalStateException occupata(Path file, Throwable causa) {
        return new IllegalStateException("Gli archivi in " + file.getParent() + " sono già usati da un'altra istanza "
                + "del servizio di stato (blocco su " + file.getFileName() + "). Fermare l'altra istanza o indicare "
                + "un'altra cartella con STATO_ARCHIVIO.", causa);
    }

    private static void chiudi(FileChannel canale) {
        if (canale == null) return;
        try {
            canale.close();
        } catch (IOException e) {
            LOG.debug("Chiusura del file di blocco non riuscita", e);
        }
    }

    @Override
    public void close() throws IOException {
        try {
            blocco.release();
        } finally {
            canale.close();
        }
    }
}
