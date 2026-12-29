package it.unina.picus.rendicontazione.applicazione;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.rendicontazione.dominio.Anagrafica;
import it.unina.picus.rendicontazione.dominio.ArchivioSchede;
import it.unina.picus.rendicontazione.dominio.CatalogoFigure;
import it.unina.picus.rendicontazione.dominio.FigureProfessionali;
import it.unina.picus.rendicontazione.dominio.Compilatori;
import it.unina.picus.rendicontazione.dominio.Compilatori.Nominativo;
import it.unina.picus.rendicontazione.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.rendicontazione.dominio.RisorsaMonitoraggioNonTrovataException;
import it.unina.picus.rendicontazione.dominio.Scheda;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.esportazione.FileExcelMonitoraggio;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;

/**
 * Download delle schede sui modelli del committente: una scheda, che scaricano il Banco e chi l'ha inviata, e per il
 * Banco tutte le schede di un trimestre in un archivio zip e i totali del trimestre. La scheda dell'operatore riporta
 * l'anagrafica registrata all'invio; quella dell'OPT il nome e il codice della struttura di oggi, dalla replica dei
 * compilatori. L'archivio zip si scrive in streaming, una scheda alla volta: la memoria non dipende da quante schede
 * ha il trimestre.
 */
@Service
public class EsportazioneSchede {

    /** Anche un surrogato spaiato, che nessuna codifica dei nomi delle voci ZIP sa scrivere. */
    private static final Pattern VIETATI_NEI_NOMI = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}\\p{Cs}]+");
    private static final int LUNGHEZZA_NOME = 80;
    /** Byte UTF-8 di un nome di file su Linux e macOS, estensione compresa. */
    private static final int BYTE_NOME_FILE = 255;
    private static final String XLSX = ".xlsx";
    /** Data delle voci dell'archivio: fissa, così due archivi con le stesse schede sono identici. */
    private static final LocalDateTime DATA_VOCI = LocalDateTime.of(2026, 1, 1, 0, 0);

    private final ArchivioSchede archivio;
    private final CatalogoFigure catalogo;
    private final ConsultazioneSchede consultazione;
    private final Compilatori nomi;
    private final FileExcelMonitoraggio excel;
    private final CalendarioMonitoraggio calendario;
    private final TransactionTemplate solaLettura;

    EsportazioneSchede(ArchivioSchede archivio, CatalogoFigure catalogo, ConsultazioneSchede consultazione,
            Compilatori nomi, FileExcelMonitoraggio excel, CalendarioMonitoraggio calendario,
            PlatformTransactionManager transazioni) {
        this.catalogo = catalogo;
        this.calendario = calendario;
        this.solaLettura = new TransactionTemplate(transazioni);
        this.solaLettura.setReadOnly(true);
        this.archivio = archivio;
        this.consultazione = consultazione;
        this.nomi = nomi;
        this.excel = excel;
    }

    /**
     * @param attore identità verificata
     * @param schedaId scheda da scaricare
     * @return la scheda in Excel
     * @throws SecurityException se l'attore non è il Banco né chi ha inviato la scheda
     * @throws RisorsaMonitoraggioNonTrovataException se il Banco cerca una scheda che non esiste
     */
    @Transactional(readOnly = true)
    public FileScaricabile scheda(IdentitaAutenticata attore, UUID schedaId) {
        Scheda scheda = consultazione.scheda(attore, schedaId);
        UUID autore = scheda.sintesi().autoreId();
        Nominativo nominativo = nomi.nominativi(Set.of(autore)).get(autore);
        String trimestre = periodo(scheda.sintesi().trimestre());
        return new FileScaricabile(nomeFile("Scheda " + intestatario(scheda, nominativo) + " " + trimestre, XLSX),
                FileScaricabile.XLSX, excel(scheda, nominativo, catalogo.figure()));
    }

    /**
     * @param attore identità verificata del Banco
     * @param trimestre trimestre delle schede
     * @return tutte le schede del trimestre in un archivio zip, nelle cartelle «operatori» e «opt», da scrivere sulla
     *     risposta. Le schede si leggono subito, in una transazione; i file Excel e l'archivio si scrivono dopo, senza
     *     tenere una connessione al database.
     * @throws SecurityException se l'attore non è il Banco
     * @throws it.unina.picus.rendicontazione.dominio.DatiSchedaNonValidiException se il trimestre non è concluso
     */
    public ArchivioZip tutte(IdentitaAutenticata attore, Trimestre trimestre) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        calendario.concluso(trimestre);
        SchedeLette lette = solaLettura.execute(stato -> leggi(trimestre));
        return new ArchivioZip(nomeFile("Schede " + periodo(trimestre), ".zip"), uscita -> scriviZip(lette, uscita));
    }

    /**
     * Scrive l'archivio una scheda alla volta: ogni file Excel si genera, si copia nello zip e si lascia.
     *
     * @param lette schede del trimestre con i nomi dei loro autori
     * @param uscita flusso della risposta; non viene chiuso
     */
    private void scriviZip(SchedeLette lette, OutputStream uscita) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new FlussoNonChiudibile(uscita))) {
            Set<String> usati = new HashSet<>();
            for (Scheda scheda : lette.schede()) {
                Nominativo nominativo = lette.nominativi().get(scheda.sintesi().autoreId());
                String cartella = scheda.sintesi().tipo() == TipoScheda.OPERATORE ? "operatori/" : "opt/";
                aggiungi(zip, unico(cartella, intestatario(scheda, nominativo), usati),
                        excel(scheda, nominativo, lette.figure()));
            }
        }
    }

    /**
     * Archivio zip pronto da scrivere.
     *
     * @param nome nome del file proposto al browser
     * @param scrittura scrive l'archivio sul flusso indicato, senza chiuderlo
     */
    public record ArchivioZip(String nome, Scrittura scrittura) {

        /** Tipo MIME dell'archivio. */
        public static final String TIPO = FileScaricabile.ZIP;
    }

    /** Scrittura di un file su un flusso aperto da chi la chiama. */
    @FunctionalInterface
    public interface Scrittura {

        /**
         * @param uscita flusso su cui scrivere; resta aperto
         * @throws IOException se il flusso non accetta i dati, per esempio perché il client ha chiuso la connessione
         */
        void scrivi(OutputStream uscita) throws IOException;
    }

    /** Lascia aperto il flusso della risposta: lo chiude il server dopo l'ultimo byte. */
    private static final class FlussoNonChiudibile extends FilterOutputStream {

        FlussoNonChiudibile(OutputStream uscita) {
            super(uscita);
        }

        @Override
        public void write(byte[] dati, int inizio, int lunghezza) throws IOException {
            out.write(dati, inizio, lunghezza);
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }

    private SchedeLette leggi(Trimestre trimestre) {
        List<Scheda> schede = new ArrayList<>(archivio.schedeDelTrimestre(trimestre, TipoScheda.OPERATORE));
        schede.addAll(archivio.schedeDelTrimestre(trimestre, TipoScheda.OPT));
        Map<UUID, Nominativo> nominativi = schede.isEmpty() ? Map.of() : nomi.nominativi(
                schede.stream().map(scheda -> scheda.sintesi().autoreId()).collect(Collectors.toSet()));
        return new SchedeLette(schede, nominativi, catalogo.figure());
    }

    /** Le schede di un trimestre con i nomi dei loro autori e le figure professionali, lette insieme. */
    private record SchedeLette(List<Scheda> schede, Map<UUID, Nominativo> nominativi, FigureProfessionali figure) {}

    /**
     * @param attore identità verificata del Banco
     * @param trimestre trimestre dei totali
     * @return i totali del trimestre in Excel
     * @throws SecurityException se l'attore non è il Banco
     * @throws it.unina.picus.rendicontazione.dominio.DatiSchedaNonValidiException se il trimestre non è concluso
     */
    @Transactional(readOnly = true)
    public FileScaricabile totali(IdentitaAutenticata attore, Trimestre trimestre) {
        RegoleAccessoMonitoraggio.verificaBanco(attore);
        calendario.concluso(trimestre);
        return new FileScaricabile(nomeFile("Totali " + periodo(trimestre), XLSX), FileScaricabile.XLSX,
                excel.totali(trimestre, archivio.totali(trimestre)));
    }

    private byte[] excel(Scheda scheda, Nominativo nominativo, FigureProfessionali figure) {
        if (scheda.sintesi().tipo() == TipoScheda.OPERATORE) {
            return excel.schedaOperatore(scheda, figure.perScheda(scheda.dati()));
        }
        return nominativo == null ? excel.schedaOpt(scheda, null, null)
                : excel.schedaOpt(scheda, nominativo.nome(), nominativo.riferimento());
    }

    private static String intestatario(Scheda scheda, Nominativo nominativo) {
        Anagrafica anagrafica = scheda.anagrafica();
        if (anagrafica != null) {
            return (anagrafica.nome() + " " + anagrafica.cognome()).strip();
        }
        return nominativo == null ? "OPT" : nominativo.nome();
    }

    private static String periodo(Trimestre trimestre) {
        return trimestre.anno() + " T" + trimestre.numero();
    }

    /**
     * Nome leggibile su ogni sistema: senza separatori di cartella né caratteri che Windows rifiuta. Il testo si
     * taglia a 80 caratteri Unicode, non unità UTF-16, così non spezza una lettera fuori dal piano base come 𐐀, e
     * quanto basta perché il nome intero, con il finale, resti entro i 255 byte che Linux e macOS ammettono.
     *
     * @param testo testo da cui ricavare il nome
     * @param finale estensione, preceduta dall'eventuale numero della copia, per esempio {@code " (2).xlsx"}
     * @return il nome del file, finale compreso
     */
    static String nomeFile(String testo, String finale) {
        String pulito = VIETATI_NEI_NOMI.matcher(testo).replaceAll(" ").replaceAll("\\s+", " ").strip();
        String tagliato = tronca(pulito, BYTE_NOME_FILE - finale.getBytes(StandardCharsets.UTF_8).length);
        return (tagliato.isEmpty() || tagliato.chars().allMatch(c -> c == '.') ? "Scheda" : tagliato) + finale;
    }

    /** Taglia sul confine di un carattere Unicode, al primo dei due limiti raggiunto. */
    private static String tronca(String testo, int byteDisponibili) {
        int fine = 0;
        for (int caratteri = 0; fine < testo.length() && caratteri < LUNGHEZZA_NOME; caratteri++) {
            int dopo = testo.offsetByCodePoints(fine, 1);
            if (testo.substring(0, dopo).getBytes(StandardCharsets.UTF_8).length > byteDisponibili) {
                break;
            }
            fine = dopo;
        }
        return testo.substring(0, fine).strip();
    }

    /** Due schede con lo stesso nome, per esempio di due omonimi, restano due file distinti. */
    static String unico(String cartella, String testo, Set<String> usati) {
        String candidato = cartella + nomeFile(testo, XLSX);
        for (int copia = 2; !usati.add(candidato.toLowerCase(Locale.ROOT)); copia++) {
            candidato = cartella + nomeFile(testo, " (" + copia + ")" + XLSX);
        }
        return candidato;
    }

    /** I file Excel sono già compressi: nell'archivio vanno così come sono. */
    private static void aggiungi(ZipOutputStream zip, String nome, byte[] contenuto) throws IOException {
        ZipEntry voce = new ZipEntry(nome);
        CRC32 controllo = new CRC32();
        controllo.update(contenuto);
        voce.setMethod(ZipEntry.STORED);
        voce.setSize(contenuto.length);
        voce.setCompressedSize(contenuto.length);
        voce.setCrc(controllo.getValue());
        voce.setTimeLocal(DATA_VOCI);
        zip.putNextEntry(voce);
        zip.write(contenuto);
        zip.closeEntry();
    }
}
