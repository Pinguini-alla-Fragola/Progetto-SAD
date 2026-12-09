package it.unina.picus.utenze.web;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.api.SedeOptNonValidaException;
import it.unina.picus.utenze.interno.applicazione.ProfiliOpt;
import it.unina.picus.utenze.interno.applicazione.ProfiliOpt.IndirizzoSuggerito;
import it.unina.picus.utenze.interno.applicazione.ProfiliOpt.ModificaProfiloOpt;
import it.unina.picus.utenze.interno.applicazione.ProfiliOpt.ProfiloOpt;
import it.unina.picus.utenze.interno.dominio.IndirizzoSede;
import it.unina.picus.utenze.interno.dominio.ProfiloNonValidoException;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;

/**
 * Profilo dell'OPT autenticata: sede e referente si salvano insieme, con un solo pulsante. La sede si sceglie
 * tra gli indirizzi suggeriti mentre si scrive; il percorso non ha identificativi, quindi nessuno può leggere o
 * cambiare il profilo di un'altra organizzazione.
 */
@RestController
@RequestMapping(value = "/api/opt/profilo", produces = MediaType.APPLICATION_JSON_VALUE)
class ProfiloOptController {

    static final String MESSAGGIO_TROPPE_RICERCHE =
            "Hai cercato troppi indirizzi di seguito. Riprova tra qualche minuto";
    static final String MESSAGGIO_NON_DISPONIBILE =
            "Non riusciamo a cercare gli indirizzi in questo momento: riprova tra qualche minuto";
    static final String CAMPO_ORARI = "orariApertura";
    static final String MESSAGGIO_ORARI_TOLTI =
            "Gli orari di apertura non fanno più parte del profilo: ricarica la pagina e salva di nuovo";
    static final String CAMPO_EMAIL = "email";
    static final String MESSAGGIO_EMAIL_TOLTA =
            "L’email per gli avvisi non fa più parte del profilo: ricarica la pagina e salva di nuovo";

    private final ProfiliOpt profili;
    private final LimitatoreRichieste limitatoreIndirizzi;

    ProfiloOptController(ProfiliOpt profili,
            @Qualifier(ConfigurazioneLimitatori.INDIRIZZI_PROFILO) LimitatoreRichieste limitatoreIndirizzi) {
        this.profili = profili;
        this.limitatoreIndirizzi = limitatoreIndirizzi;
    }

    @GetMapping
    ProfiloJson profilo(IdentitaAutenticata opt) {
        return ProfiloJson.di(profili.consulta(opt));
    }

    /**
     * Indirizzi del comune del profilo che corrispondono al testo scritto finora.
     *
     * @param opt identità ricavata dal server
     * @param testo via e, se c'è, numero civico
     * @return al più qualche indirizzo, ciascuno con la scelta da rimandare al salvataggio
     */
    @GetMapping("/indirizzi")
    List<IndirizzoSuggerito> indirizzi(IdentitaAutenticata opt, @RequestParam(required = false) String testo) {
        // Ogni ricerca nuova interroga il servizio esterno di localizzazione: un limite per account ne protegge l'uso.
        if (limitatoreIndirizzi.ammetti(opt.accountId().toString()).isEmpty()) {
            throw new TroppeRicercheException();
        }
        return profili.suggerisciIndirizzi(opt, testo);
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ProfiloJson aggiorna(IdentitaAutenticata opt, @RequestBody CorpoProfilo corpo) {
        // Una pagina aperta prima della V75 manda ancora gli orari, una aperta prima della V76 l'email per gli avvisi:
        // vuoti non contano e il resto si salva, scritti non hanno più dove andare e la pagina va ricaricata.
        if (scritto(corpo.orariApertura())) {
            throw new CampoToltoException(CAMPO_ORARI, MESSAGGIO_ORARI_TOLTI);
        }
        if (scritto(corpo.email())) {
            throw new CampoToltoException(CAMPO_EMAIL, MESSAGGIO_EMAIL_TOLTA);
        }
        return ProfiloJson.di(profili.aggiorna(opt, new ModificaProfiloOpt(corpo.sede(), corpo.nome(),
                corpo.cognome(), corpo.telefono())));
    }

    private static boolean scritto(String valore) {
        return valore != null && !valore.isBlank();
    }

    @ExceptionHandler(ProfiloNonValidoException.class)
    ResponseEntity<ErroreApi> nonValido(ProfiloNonValidoException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(CampoToltoException.class)
    ResponseEntity<ErroreApi> campoTolto(CampoToltoException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(ex.campo, ex.getMessage()));
    }

    @ExceptionHandler(SedeOptNonValidaException.class)
    ResponseEntity<ErroreApi> sedeNonValida(SedeOptNonValidaException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of(ex.campo(), ex.getMessage()));
    }

    @ExceptionHandler(LocalizzazioneNonDisponibileException.class)
    ResponseEntity<ErroreApi> localizzazioneNonDisponibile() {
        return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, MESSAGGIO_NON_DISPONIBILE,
                Map.of(IndirizzoSede.CAMPO, MESSAGGIO_NON_DISPONIBILE));
    }

    @ExceptionHandler(TroppeRicercheException.class)
    ResponseEntity<ErroreApi> troppeRicerche() {
        return ErroreApi.risposta(HttpStatus.TOO_MANY_REQUESTS, MESSAGGIO_TROPPE_RICERCHE,
                Map.of(IndirizzoSede.CAMPO, MESSAGGIO_TROPPE_RICERCHE));
    }

    /**
     * Corpo del salvataggio: solo testi. La sede è la scelta firmata di un indirizzo suggerito, oppure {@code null}
     * per lasciarla com'è.
     *
     * @param sede scelta firmata dell'indirizzo
     * @param nome nome del referente
     * @param cognome cognome del referente
     * @param telefono telefono del referente
     * @param email campo delle pagine aperte prima della V76: vuoto si ignora, scritto dà 400
     * @param orariApertura campo delle pagine aperte prima della V75: vuoto si ignora, scritto dà 400
     */
    @JsonRigoroso(campo = "profilo", messaggio = CorpoProfilo.SOLO_TESTO)
    record CorpoProfilo(
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String sede,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String nome,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String cognome,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String telefono,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String email,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String orariApertura) {

        static final String SOLO_TESTO = "Indica i dati del profilo come testo";
    }

    /**
     * Profilo come lo legge la pagina: i campi non indicati valgono {@code null}.
     *
     * @param sede via e numero civico della sede
     * @param nome nome del referente
     * @param cognome cognome del referente
     * @param telefono telefono del referente
     */
    record ProfiloJson(String sede, String nome, String cognome, String telefono) {

        static ProfiloJson di(ProfiloOpt profilo) {
            ReferenteOpt referente = profilo.referente();
            return referente == null
                    ? new ProfiloJson(profilo.sede(), null, null, null)
                    : new ProfiloJson(profilo.sede(), referente.nome(), referente.cognome(), referente.telefono());
        }
    }

    /** Campo scritto da una pagina aperta prima che il profilo lo perdesse: orari di apertura o email per gli avvisi. */
    static final class CampoToltoException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private final String campo;

        CampoToltoException(String campo, String messaggio) {
            super(messaggio, null, false, false);
            this.campo = campo;
        }
    }

    /** Ricerche di indirizzi oltre il limite per account. */
    static final class TroppeRicercheException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TroppeRicercheException() {
            super(MESSAGGIO_TROPPE_RICERCHE, null, false, false);
        }
    }
}
