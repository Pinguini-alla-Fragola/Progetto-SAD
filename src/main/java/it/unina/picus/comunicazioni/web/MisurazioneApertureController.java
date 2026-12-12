package it.unina.picus.comunicazioni.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonInclude;

import it.unina.picus.comunicazioni.interno.applicazione.ImpostazioneModificataException;
import it.unina.picus.comunicazioni.interno.applicazione.MisurazioneAperture;
import it.unina.picus.comunicazioni.interno.applicazione.MisurazioneAperture.RiepilogoMisurazione;
import it.unina.picus.comunicazioni.interno.applicazione.MisurazioneAperture.StatoMisurazione;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Misurazione delle aperture delle email per il solo Banco (#262): l'interruttore, nelle impostazioni protette, e il
 * riepilogo per mese d'invio e genere. Il riepilogo non dà mai dettagli per destinatario né totali: un gruppo in corso
 * o sotto la soglia arriva senza conteggi.
 */
@RestController
@RequestMapping(value = "/api/comunicazioni", produces = MediaType.APPLICATION_JSON_VALUE)
class MisurazioneApertureController {

    static final String PERCORSO_IMPOSTAZIONE = "/api/comunicazioni/misurazione-aperture";
    static final String PERCORSO_RIEPILOGO = "/api/comunicazioni/aperture-email";

    static final String MESSAGGIO_ATTIVA = "Indica se la misurazione è attiva.";
    static final String MESSAGGIO_REVISIONE = "Indica la revisione letta, come intero non negativo.";

    private final MisurazioneAperture misurazione;

    MisurazioneApertureController(MisurazioneAperture misurazione) {
        this.misurazione = misurazione;
    }

    @GetMapping("/misurazione-aperture")
    ImpostazioneJson impostazione(IdentitaAutenticata attore) {
        return ImpostazioneJson.da(misurazione.impostazione(attore));
    }

    @PutMapping(value = "/misurazione-aperture", consumes = MediaType.APPLICATION_JSON_VALUE)
    ImpostazioneJson aggiorna(IdentitaAutenticata attore, @RequestBody ModificaJson corpo) {
        if (corpo.attiva() == null) {
            throw new CampoNonValidoException("attiva", MESSAGGIO_ATTIVA);
        }
        if (corpo.versioneRecord() == null || corpo.versioneRecord() < 0) {
            throw new CampoNonValidoException("versioneRecord", MESSAGGIO_REVISIONE);
        }
        return ImpostazioneJson.da(misurazione.aggiorna(attore, corpo.attiva(), corpo.versioneRecord()));
    }

    @GetMapping("/aperture-email")
    ApertureJson riepilogo(IdentitaAutenticata attore) {
        return ApertureJson.da(misurazione.riepilogo(attore));
    }

    @ExceptionHandler(CampoNonValidoException.class)
    ResponseEntity<ErroreApi> campoNonValido(CampoNonValidoException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(ex.campo, ex.getMessage()));
    }

    @ExceptionHandler(ImpostazioneModificataException.class)
    ResponseEntity<ErroreApi> modificata(ImpostazioneModificataException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    /**
     * Modifica dell'interruttore. La revisione è un intero: un numero con decimali o un testo danno 400.
     *
     * @param attiva {@code true} per misurare le email di chi ha dato il consenso
     * @param versioneRecord revisione letta, che il Banco modifica
     */
    @JsonRigoroso(campo = "misurazione", messaggio = "Usa solo i campi attiva e versioneRecord.")
    record ModificaJson(@FormatoJson(MESSAGGIO_ATTIVA) Boolean attiva,
            @FormatoJson(MESSAGGIO_REVISIONE) Long versioneRecord) {}

    /**
     * Interruttore per il Banco.
     *
     * @param attiva {@code true} se le email di chi ha dato il consenso si misurano
     * @param versioneRecord revisione da indicare per cambiarlo
     * @param aggiornataIl istante dell'ultima modifica, {@code null} se vale quella iniziale
     * @param testiDiProva {@code true} se Termini e informativa sono ancora versioni di prova
     */
    record ImpostazioneJson(boolean attiva, long versioneRecord, Instant aggiornataIl, boolean testiDiProva) {

        static ImpostazioneJson da(StatoMisurazione stato) {
            var impostazione = stato.impostazione();
            return new ImpostazioneJson(impostazione.attiva(), impostazione.versioneRecord(),
                    impostazione.aggiornataIl(), stato.testiDiProva());
        }
    }

    /**
     * Riepilogo per il Banco.
     *
     * @param misurazioneAttiva {@code true} se le email di chi ha dato il consenso si misurano adesso
     * @param gruppi un gruppo per mese d'invio e genere con almeno un invio misurato, dal mese più recente
     */
    record ApertureJson(boolean misurazioneAttiva, List<RiepilogoJson> gruppi) {

        static ApertureJson da(RiepilogoMisurazione riepilogo) {
            return new ApertureJson(riepilogo.misurazioneAttiva(),
                    riepilogo.gruppi().stream().map(RiepilogoJson::da).toList());
        }
    }

    /**
     * Riepilogo di un gruppo. I conteggi mancano, non valgono zero, se lo stato non è {@code DEFINITIVO}.
     *
     * @param mese mese d'invio nell'ora di Roma, per esempio {@code 2026-12}
     * @param genere {@code COMUNICAZIONE} o {@code PROMEMORIA}, solleciti compresi
     * @param stato {@code IN_CORSO}, {@code DATI_INSUFFICIENTI} o {@code DEFINITIVO}
     * @param definitivoDal istante da cui il riepilogo del mese è definitivo
     * @param invii invii riusciti con l'immagine, solo se definitivo
     * @param aperture invii con almeno un caricamento valido nelle prime 168 ore, solo se definitivo
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RiepilogoJson(String mese, String genere, String stato, Instant definitivoDal, Integer invii,
            Integer aperture) {

        static RiepilogoJson da(RiepilogoAperture riepilogo) {
            return new RiepilogoJson(riepilogo.mese().toString().substring(0, 7), riepilogo.genere().name(),
                    riepilogo.stato().name(), riepilogo.definitivoDal(),
                    riepilogo.invii().isPresent() ? riepilogo.invii().getAsInt() : null,
                    riepilogo.aperture().isPresent() ? riepilogo.aperture().getAsInt() : null);
        }
    }

    /** Un campo del corpo manca o non è valido. */
    static final class CampoNonValidoException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final String campo;

        CampoNonValidoException(String campo, String messaggio) {
            super(messaggio);
            this.campo = campo;
        }
    }
}
