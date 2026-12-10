package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.CatalogoApi.OffertaOpt;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.catalogo.interno.applicazione.MisuraNonOffribileException;
import it.unina.picus.catalogo.interno.dominio.OffertaNonTrovataException;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Adattatore REST per consultare, dichiarare e ritirare le offerte delle OPT. */
@RestController
@RequestMapping(value = "/api/catalogo/offerte-opt", produces = MediaType.APPLICATION_JSON_VALUE)
public class OffertaOptController {
    private final GestioneOffertaOptApi offerta;

    /**
     * Collega l'adattatore REST ai casi d'uso dell'offerta.
     *
     * @param offerta servizio applicativo delle offerte OPT
     */
    public OffertaOptController(GestioneOffertaOptApi offerta) {
        this.offerta = offerta;
    }

    /**
     * Legge l'offerta corrente dell'OPT indicata.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param optId account dell'OPT da consultare
     * @return dichiarazioni correnti visibili al Banco o al titolare
     */
    @GetMapping("/{optId}")
    public List<OffertaOpt> elenco(IdentitaAutenticata attore, @PathVariable UUID optId) {
        return offerta.elencoOffertaOpt(attore, optId);
    }

    /**
     * Dichiara o aggiorna la misura offerta dall'OPT autenticata.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param misuraId identificativo della misura da offrire
     * @param corpo corpo JSON con il solo campo booleano {@code tramiteProfessionista}
     */
    @PutMapping(value = "/misure/{misuraId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registra(IdentitaAutenticata attore, @PathVariable long misuraId, @RequestBody OffertaJson corpo) {
        offerta.registraOffertaOpt(attore, misuraId, corpo.valore());
    }

    /**
     * Aggiunge all'offerta della OPT autenticata più misure con la stessa modalità, in un solo comando.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param corpo corpo JSON con le misure ({@code misure}) e il booleano {@code tramiteProfessionista}
     */
    @PutMapping(value = "/misure", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registraTutte(IdentitaAutenticata attore, @RequestBody OfferteJson corpo) {
        offerta.registraOfferteOpt(attore, corpo.misureScelte(), corpo.valore());
    }

    /**
     * Ritira la dichiarazione corrente della OPT autenticata.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param misuraId identificativo della misura da ritirare
     */
    @DeleteMapping("/misure/{misuraId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ritira(IdentitaAutenticata attore, @PathVariable long misuraId) {
        offerta.ritiraOffertaOpt(attore, misuraId);
    }

    /** Traduce il rifiuto di una misura sconosciuta o disattivata in un errore sul campo. */
    @ExceptionHandler(MisuraNonOffribileException.class)
    ResponseEntity<ErroreApi> misuraNonOffribile(MisuraNonOffribileException ex) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Misura non selezionabile",
                Map.of("misuraId", ex.getMessage()));
    }

    /** Segnala una OPT sconosciuta o una dichiarazione corrente assente. */
    @ExceptionHandler(OffertaNonTrovataException.class)
    ResponseEntity<ErroreApi> nonTrovata(OffertaNonTrovataException ex) {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, ex.getMessage());
    }
}
