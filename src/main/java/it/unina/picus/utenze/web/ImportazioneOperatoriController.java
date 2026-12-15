package it.unina.picus.utenze.web;

import java.io.IOException;
import java.time.Clock;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.EsportazioneOperatoriService;
import it.unina.picus.utenze.interno.applicazione.ImportazioneOperatoriService;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt;

/** Scambio CSV degli operatori riservato al Banco: download dell'anagrafica, controllo del file e importazione. */
@RestController
class ImportazioneOperatoriController extends ScambioCsvBanco {

    private final ImportazioneOperatoriService importazione;
    private final EsportazioneOperatoriService esportazione;

    ImportazioneOperatoriController(ImportazioneOperatoriService importazione,
            EsportazioneOperatoriService esportazione, Clock clock) {
        super(clock);
        this.importazione = importazione;
        this.esportazione = esportazione;
    }

    /**
     * Scarica l'anagrafica degli operatori attivi e da attivare, nello stesso tracciato del modello di importazione.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @return allegato CSV UTF-8, con la sola intestazione se non ci sono operatori
     * @throws IOException se la generazione del file non riesce
     */
    @GetMapping("/api/operatori/anagrafica.csv")
    ResponseEntity<byte[]> esporta(IdentitaAutenticata attore) throws IOException {
        return allegato("PICUS_operatori", esportazione.esporta(attore));
    }

    /**
     * Controlla il CSV senza registrare nulla, per mostrare al Banco cosa succederebbe prima della conferma.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param file parte multipart contenente il CSV
     * @return esiti previsti per riga
     */
    @PostMapping(path = "/api/operatori/importazioni/verifica", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ReportImportazioneOpt> verifica(IdentitaAutenticata attore,
            @RequestPart("file") MultipartFile file) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(importazione.verifica(attore, contenuto(file)));
    }

    /**
     * Crea gli operatori delle righe valide dopo la conferma del Banco.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param file parte multipart contenente il CSV
     * @return esiti per riga
     */
    @PostMapping(path = "/api/operatori/importazioni", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ReportImportazioneOpt importa(IdentitaAutenticata attore, @RequestPart("file") MultipartFile file) {
        return importazione.importa(attore, contenuto(file));
    }
}
