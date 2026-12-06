package it.unina.picus.utenze.web;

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

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import it.unina.picus.utenze.web.TemiDisponibili.TemaDisponibile;

/**
 * Tema dell'interfaccia dell'account autenticato. Il percorso non contiene un account: lettura e modifica valgono
 * sempre per l'account della sessione.
 */
@RestController
@RequestMapping(value = "/api/account/tema", produces = MediaType.APPLICATION_JSON_VALUE)
class TemaAccountController {

    static final String CAMPO = "tema";
    static final String MESSAGGIO_TEMA = "Scegli uno dei temi disponibili.";

    private final PreferenzeAccount preferenze;

    TemaAccountController(PreferenzeAccount preferenze) {
        this.preferenze = preferenze;
    }

    @GetMapping
    TemaAccount leggi(IdentitaAutenticata account) {
        var intestazione = preferenze.intestazione(account.accountId())
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));
        return TemaAccount.di(intestazione.tema());
    }

    /**
     * Salva il tema scelto e restituisce lo stesso corpo della lettura.
     *
     * @param account identità ricavata dal server
     * @param corpo oggetto con il solo campo {@code tema}
     * @return tema salvato ed elenco dei temi
     */
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    TemaAccount scegli(IdentitaAutenticata account, @RequestBody CorpoTema corpo) {
        TemaInterfaccia tema = TemaInterfaccia.conCodice(corpo.tema()).orElseThrow(TemaNonDisponibileException::new);
        preferenze.scegliTema(account.accountId(), tema);
        return TemaAccount.di(tema);
    }

    @ExceptionHandler(TemaNonDisponibileException.class)
    ResponseEntity<ErroreApi> temaNonDisponibile() {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, MESSAGGIO_TEMA, Map.of(CAMPO, MESSAGGIO_TEMA));
    }

    @ExceptionHandler(UtenzaNonTrovataException.class)
    ResponseEntity<ErroreApi> accountNonTrovato(UtenzaNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /**
     * Tema dell'account e temi fra cui può scegliere.
     *
     * @param tema codice del tema scelto
     * @param temi temi disponibili, nell'ordine in cui mostrarli
     */
    record TemaAccount(String tema, List<TemaDisponibile> temi) {

        static TemaAccount di(TemaInterfaccia tema) {
            return new TemaAccount(tema.name(), TemiDisponibili.ELENCO);
        }
    }

    /**
     * Corpo della modifica: un numero, un booleano o un campo in più non diventano un tema.
     *
     * @param tema codice di un tema dell'elenco
     */
    @JsonRigoroso(campo = CAMPO, messaggio = MESSAGGIO_TEMA)
    record CorpoTema(@FormatoJson(MESSAGGIO_TEMA) String tema) {}

    /** Codice assente o fuori dall'elenco dei temi. */
    static final class TemaNonDisponibileException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TemaNonDisponibileException() {
            super(MESSAGGIO_TEMA);
        }
    }
}
