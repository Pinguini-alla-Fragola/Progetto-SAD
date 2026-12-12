package it.unina.picus.utenze.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import it.unina.picus.utenze.web.OpzioniInterfaccia.Opzione;

/**
 * Tema e aspetto dell'interfaccia dell'account autenticato. Il percorso non contiene un account: lettura e modifica
 * valgono sempre per l'account della sessione.
 */
@RestController
@RequestMapping(value = "/api/account/tema", produces = MediaType.APPLICATION_JSON_VALUE)
class TemaAccountController {

    static final String CAMPO_TEMA = "tema";
    static final String CAMPO_ASPETTO = "aspetto";
    static final String MESSAGGIO_TEMA = "Scegli uno dei temi disponibili.";
    static final String MESSAGGIO_ASPETTO = "Scegli uno degli aspetti disponibili.";
    static final String MESSAGGIO_CORPO = "Indica soltanto tema e aspetto.";
    static final String MESSAGGIO_ENTRAMBI = "Scegli un tema e un aspetto fra quelli disponibili.";

    private final PreferenzeAccount preferenze;

    TemaAccountController(PreferenzeAccount preferenze) {
        this.preferenze = preferenze;
    }

    @GetMapping
    TemaAccount leggi(IdentitaAutenticata account) {
        Intestazione intestazione = preferenze.intestazione(account.accountId())
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));
        return TemaAccount.di(intestazione.tema(), intestazione.aspetto());
    }

    /**
     * Salva tema e aspetto insieme e restituisce lo stesso corpo della lettura. Se uno dei due non è nell'elenco non
     * salva nulla: la scelta dell'account resta quella di prima, intera.
     *
     * @param account identità ricavata dal server
     * @param corpo oggetto con i soli campi {@code tema} e {@code aspetto}
     * @return tema e aspetto salvati, con gli elenchi fra cui scegliere
     */
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    TemaAccount scegli(IdentitaAutenticata account, @RequestBody CorpoTema corpo) {
        Optional<TemaInterfaccia> tema = TemaInterfaccia.conCodice(corpo.tema());
        Optional<AspettoInterfaccia> aspetto = AspettoInterfaccia.conCodice(corpo.aspetto());
        if (tema.isEmpty() || aspetto.isEmpty()) {
            throw new SceltaNonDisponibileException(tema.isEmpty(), aspetto.isEmpty());
        }
        preferenze.scegliInterfaccia(account.accountId(), tema.get(), aspetto.get());
        return TemaAccount.di(tema.get(), aspetto.get());
    }

    @ExceptionHandler(SceltaNonDisponibileException.class)
    ResponseEntity<ErroreApi> sceltaNonDisponibile(SceltaNonDisponibileException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, ex.getMessage(), ex.campi());
    }

    @ExceptionHandler(UtenzaNonTrovataException.class)
    ResponseEntity<ErroreApi> accountNonTrovato(UtenzaNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /**
     * Tema e aspetto dell'account, con i temi e gli aspetti fra cui può scegliere.
     *
     * @param tema codice del tema scelto
     * @param aspetto codice dell'aspetto scelto
     * @param temi temi disponibili, nell'ordine in cui mostrarli
     * @param aspetti aspetti disponibili, nell'ordine in cui mostrarli
     */
    record TemaAccount(String tema, String aspetto, List<Opzione> temi, List<Opzione> aspetti) {

        static TemaAccount di(TemaInterfaccia tema, AspettoInterfaccia aspetto) {
            return new TemaAccount(tema.name(), aspetto.name(), OpzioniInterfaccia.TEMI, OpzioniInterfaccia.ASPETTI);
        }
    }

    /**
     * Corpo della modifica: un numero, un booleano o un campo in più non diventano un tema o un aspetto.
     *
     * @param tema codice di un tema dell'elenco
     * @param aspetto codice di un aspetto dell'elenco
     */
    @JsonRigoroso(campo = CAMPO_TEMA, messaggio = MESSAGGIO_CORPO)
    record CorpoTema(@FormatoJson(MESSAGGIO_TEMA) String tema, @FormatoJson(MESSAGGIO_ASPETTO) String aspetto) {}

    /** Tema o aspetto assente o fuori dal suo elenco: l'errore indica ogni campo da correggere. */
    static final class SceltaNonDisponibileException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private final boolean temaMancante;
        private final boolean aspettoMancante;

        SceltaNonDisponibileException(boolean temaMancante, boolean aspettoMancante) {
            super(messaggio(temaMancante, aspettoMancante));
            this.temaMancante = temaMancante;
            this.aspettoMancante = aspettoMancante;
        }

        private static String messaggio(boolean temaMancante, boolean aspettoMancante) {
            if (temaMancante && aspettoMancante) {
                return MESSAGGIO_ENTRAMBI;
            }
            return temaMancante ? MESSAGGIO_TEMA : MESSAGGIO_ASPETTO;
        }

        Map<String, String> campi() {
            Map<String, String> campi = new LinkedHashMap<>();
            if (temaMancante) {
                campi.put(CAMPO_TEMA, MESSAGGIO_TEMA);
            }
            if (aspettoMancante) {
                campi.put(CAMPO_ASPETTO, MESSAGGIO_ASPETTO);
            }
            return campi;
        }
    }
}
