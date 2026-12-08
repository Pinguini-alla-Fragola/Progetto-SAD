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
 * Profilo dell'OPT autenticata: sede, orari e referente si salvano insieme, con un solo pulsante. La sede si sceglie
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
        return ProfiloJson.di(profili.aggiorna(opt, new ModificaProfiloOpt(corpo.sede(), corpo.orariApertura(),
                corpo.nome(), corpo.cognome(), corpo.telefono(), corpo.email())));
    }

    @ExceptionHandler(ProfiloNonValidoException.class)
    ResponseEntity<ErroreApi> nonValido(ProfiloNonValidoException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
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
     * @param orariApertura orari di apertura
     * @param nome nome del referente
     * @param cognome cognome del referente
     * @param telefono telefono del referente
     * @param email email per gli avvisi
     */
    @JsonRigoroso(campo = "profilo", messaggio = CorpoProfilo.SOLO_TESTO)
    record CorpoProfilo(
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String sede,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String orariApertura,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String nome,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String cognome,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String telefono,
            @FormatoJson(CorpoProfilo.SOLO_TESTO) String email) {

        static final String SOLO_TESTO = "Indica i dati del profilo come testo";
    }

    /**
     * Profilo come lo legge la pagina: i campi non indicati valgono {@code null}.
     *
     * @param sede via e numero civico della sede
     * @param orariApertura orari di apertura
     * @param nome nome del referente
     * @param cognome cognome del referente
     * @param telefono telefono del referente
     * @param email email per gli avvisi
     */
    record ProfiloJson(String sede, String orariApertura, String nome, String cognome, String telefono,
            String email) {

        static ProfiloJson di(ProfiloOpt profilo) {
            ReferenteOpt referente = profilo.referente();
            return referente == null
                    ? new ProfiloJson(profilo.sede(), profilo.orariApertura(), null, null, null, null)
                    : new ProfiloJson(profilo.sede(), profilo.orariApertura(), referente.nome(), referente.cognome(),
                            referente.telefono(), referente.email());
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
