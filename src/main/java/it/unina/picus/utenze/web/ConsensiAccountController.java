package it.unina.picus.utenze.web;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.ConsensiAccount;
import it.unina.picus.utenze.interno.applicazione.ConsensiAccount.StatoConsensi;
import it.unina.picus.utenze.interno.dominio.SceltaConsenso;
import it.unina.picus.utenze.interno.dominio.TestoLegale;

/**
 * Scelte di OPT e operatori sui testi (#262): i Termini accettati all'attivazione e il consenso alla misurazione delle
 * aperture delle email, che si dà o si revoca dal profilo. Il percorso non contiene un account: valgono sempre per
 * l'account della sessione. Il link delle email misurate porta a {@code /account/preferenze-email}, che apre il profilo
 * del ruolo.
 */
@Controller
class ConsensiAccountController {

    static final String MESSAGGIO_CONSENSO = "Indica se acconsenti con vero o falso.";

    private final ConsensiAccount consensi;

    ConsensiAccountController(ConsensiAccount consensi) {
        this.consensi = consensi;
    }

    @GetMapping(value = "/api/account/consensi", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    ConsensiJson leggi(IdentitaAutenticata account) {
        return ConsensiJson.da(consensi.stato(account));
    }

    /**
     * Dà o revoca il consenso alla misurazione, sulla versione dell'informativa in vigore.
     *
     * @param account identità della sessione
     * @param corpo oggetto con il solo campo {@code consenso}
     * @return le scelte dopo la registrazione
     */
    @PutMapping(value = "/api/account/consensi/misurazione", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    ConsensiJson scegli(IdentitaAutenticata account, @RequestBody SceltaMisurazioneJson corpo) {
        if (corpo.consenso() == null) {
            throw new SceltaMancanteException();
        }
        return ConsensiJson.da(consensi.scegliMisurazione(account, corpo.consenso()));
    }

    /** Il link delle email misurate apre la sezione del profilo dove si cambia la scelta. */
    @GetMapping(ConsensiMisurazioneApi.PERCORSO_PREFERENZE)
    String preferenze(IdentitaAutenticata account) {
        return "redirect:" + TestataAccount.SezioneAccount.di(account.ruolo()).indirizzo();
    }

    @ExceptionHandler(SceltaMancanteException.class)
    ResponseEntity<ErroreApi> sceltaMancante() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, MESSAGGIO_CONSENSO, Map.of("consenso", MESSAGGIO_CONSENSO));
    }

    /** Corpo della scelta: un booleano obbligatorio. */
    @JsonRigoroso(campo = "consenso", messaggio = "Indica soltanto il campo consenso.")
    record SceltaMisurazioneJson(@FormatoJson(MESSAGGIO_CONSENSO) Boolean consenso) {}

    /** La scelta non è arrivata. */
    static final class SceltaMancanteException extends RuntimeException {
        SceltaMancanteException() {
            super(MESSAGGIO_CONSENSO);
        }
    }

    /**
     * Scelte dell'account con i testi a cui si riferiscono.
     *
     * @param termini accettazione dei Termini
     * @param misurazione scelta sulla misurazione delle aperture
     */
    record ConsensiJson(SceltaJson termini, MisurazioneJson misurazione) {

        static ConsensiJson da(StatoConsensi stato) {
            SceltaConsenso termini = stato.termini().orElse(null);
            SceltaConsenso misurazione = stato.misurazione().orElse(null);
            return new ConsensiJson(
                    new SceltaJson(termini != null && termini.accettato(), versione(termini), istante(termini),
                            TestoLegale.TERMINI.versione(), TestoLegale.TERMINI.indirizzo()),
                    new MisurazioneJson(stato.misurazioneAttiva(), misurazione != null && misurazione.accettato(),
                            versione(misurazione), istante(misurazione), TestoLegale.INFORMATIVA.versione(),
                            TestoLegale.INFORMATIVA.indirizzo()));
        }

        private static String versione(SceltaConsenso scelta) {
            return scelta == null ? null : scelta.versione();
        }

        private static Instant istante(SceltaConsenso scelta) {
            return scelta == null ? null : scelta.sceltoIl();
        }
    }

    /**
     * Accettazione dei Termini.
     *
     * @param accettati {@code true} se l'account li ha accettati; un account attivato prima della #262 non ha scelte
     * @param versione versione accettata, {@code null} se non c'è
     * @param sceltaIl istante dell'accettazione, {@code null} se non c'è
     * @param versioneInVigore versione del testo in vigore
     * @param indirizzo pagina del testo
     */
    record SceltaJson(boolean accettati, String versione, Instant sceltaIl, String versioneInVigore,
            String indirizzo) {}

    /**
     * Consenso alla misurazione delle aperture.
     *
     * @param attiva {@code true} se le prossime email dell'account si misurano: consenso sulla versione in vigore
     * @param consenso {@code true} se l'ultima scelta è un consenso, anche su una versione precedente del testo
     * @param versione versione su cui l'account ha scelto, {@code null} se non ha mai scelto
     * @param sceltaIl istante dell'ultima scelta, {@code null} se non ha mai scelto
     * @param versioneInVigore versione dell'informativa in vigore
     * @param indirizzo pagina dell'informativa
     */
    record MisurazioneJson(boolean attiva, boolean consenso, String versione, Instant sceltaIl,
            String versioneInVigore, String indirizzo) {}
}
