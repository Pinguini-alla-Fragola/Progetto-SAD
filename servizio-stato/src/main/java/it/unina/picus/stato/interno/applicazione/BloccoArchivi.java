package it.unina.picus.stato.interno.applicazione;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Garantisce un solo scrittore sugli archivi: all'avvio prende il blocco esclusivo di un file {@code .lock} in ogni
 * cartella che contiene un file scrivibile, cioè quella dello storico e quelle degli archivi del team quando hanno un
 * percorso proprio. Una seconda istanza che punta anche a uno solo degli stessi archivi, per esempio durante un
 * rilascio sovrapposto o con due storici distinti e lo stesso file degli incidenti, non parte e lo spiega, invece di
 * sovrascrivere in silenzio i dati dell'altra. I blocchi si rilasciano alla chiusura del contesto o, se il processo
 * termina, dal sistema operativo.
 */
final class BloccoArchivi implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(BloccoArchivi.class);
    static final String NOME = ".lock";

    private record Presa(FileChannel canale, FileLock blocco) {}

    private final List<Presa> prese;

    private BloccoArchivi(List<Presa> prese) {
        this.prese = prese;
    }

    /** Blocca le cartelle di tutti i file in cui il servizio scrive. */
    static BloccoArchivi prendi(PercorsiArchivi percorsi) {
        return prendi(percorsi.scrivibili().stream().map(file -> file.toAbsolutePath().normalize().getParent())
                .toList());
    }

    static BloccoArchivi prendi(Path cartella) {
        return prendi(List.of(cartella));
    }

    /** In ordine di percorso, così due istanze che condividono più cartelle le contendono nello stesso ordine. */
    static BloccoArchivi prendi(Collection<Path> cartelle) {
        var ordinate = new TreeSet<Path>();
        cartelle.forEach(cartella -> ordinate.add(cartella.toAbsolutePath().normalize()));
        var prese = new ArrayList<Presa>();
        try {
            for (Path cartella : ordinate) prese.add(blocca(cartella.resolve(NOME)));
        } catch (RuntimeException e) {
            prese.reversed().forEach(BloccoArchivi::rilascia);
            throw e;
        }
        LOG.info("Archivi del servizio di stato in uso esclusivo: {}", ordinate);
        return new BloccoArchivi(List.copyOf(prese));
    }

    private static Presa blocca(Path file) {
        FileChannel canale = null;
        try {
            Files.createDirectories(file.getParent());
            canale = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock blocco = canale.tryLock();
            if (blocco == null) throw occupata(file, null);
            return new Presa(canale, blocco);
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
                + "altri percorsi con STATO_ARCHIVIO, STATO_ARCHIVIO_INCIDENTI e STATO_ARCHIVIO_MANUTENZIONI.", causa);
    }

    private static void rilascia(Presa presa) {
        try {
            presa.blocco().release();
        } catch (IOException e) {
            LOG.debug("Rilascio del blocco degli archivi non riuscito", e);
        } finally {
            chiudi(presa.canale());
        }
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
    public void close() {
        prese.reversed().forEach(BloccoArchivi::rilascia);
    }
}
