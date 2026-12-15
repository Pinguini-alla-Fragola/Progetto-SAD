package it.unina.picus.utenze.web;

import java.io.IOException;
import java.time.Clock;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.AnteprimaImportazioneOpt;
import it.unina.picus.utenze.interno.applicazione.EsportazioneOptService;
import it.unina.picus.utenze.interno.applicazione.ImportazioneOptService;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt;
import jakarta.servlet.http.HttpSession;

/** Scambio CSV delle OPT riservato al Banco, dal download al controllo e alla conferma. */
@RestController
class ImportazioneOptController extends ScambioCsvBanco {

    private final ImportazioneOptService importazione;
    private final EsportazioneOptService esportazione;

    ImportazioneOptController(ImportazioneOptService importazione, EsportazioneOptService esportazione, Clock clock) {
        super(clock);
        this.importazione = importazione;
        this.esportazione = esportazione;
    }

    /**
     * Scarica l'anagrafica completa, con la data italiana del download e senza copie in cache.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @return allegato CSV UTF-8, con la sola intestazione se non ci sono OPT esportabili
     * @throws IOException se la generazione del file non riesce
     */
    @GetMapping("/api/opt/anagrafica.csv")
    ResponseEntity<byte[]> esporta(IdentitaAutenticata attore) throws IOException {
        return allegato("PICUS_OPT", esportazione.esporta(attore));
    }

    /**
     * Elabora il CSV inviato dopo la conferma del Banco.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param file parte multipart contenente il CSV
     * @param sessione sessione del Banco che ha visto il confronto
     * @param controllo identificativo facoltativo del controllo nella scheda corrente
     * @return report degli esiti per riga
     */
    @PostMapping(path = "/api/opt/importazioni", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ReportImportazioneOpt importa(IdentitaAutenticata attore, @RequestPart("file") MultipartFile file,
            HttpSession sessione,
            @RequestHeader(value = AvvisiSedeInSessione.INTESTAZIONE, required = false) UUID controllo) {
        var avvisi = AvvisiSedeInSessione.preleva(sessione, controllo);
        return importazione.importa(attore, contenuto(file), avvisi);
    }

    /**
     * Controlla il CSV senza registrare nulla, per mostrare al Banco cosa succederebbe prima della conferma.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param file parte multipart contenente il CSV
     * @param sessione sessione in cui conservare gli avvisi di rimozione
     * @param controllo identificativo facoltativo associato alla scelta del file
     * @return report degli esiti previsti per riga
     */
    @PostMapping(path = "/api/opt/importazioni/verifica", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<AnteprimaImportazioneOpt> verifica(IdentitaAutenticata attore,
            @RequestPart("file") MultipartFile file, HttpSession sessione,
            @RequestHeader(value = AvvisiSedeInSessione.INTESTAZIONE, required = false) UUID controllo) {
        var avvio = AvvisiSedeInSessione.inizia(sessione, controllo);
        var verifica = importazione.verificaConAvvisi(attore, contenuto(file));
        avvio.completa(sessione, verifica.avvisi());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(verifica.anteprima());
    }
}
