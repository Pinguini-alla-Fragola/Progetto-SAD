package it.unina.picus.comunicazioni.web;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.interno.applicazione.ServizioNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.ParametriElenco;
import it.unina.picus.shared.ParametriElencoNonValidiException;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Centro notifiche dell'account in sessione (#383): elenco, contatore delle non lette e lettura. */
@RestController
@RequestMapping(value = "/api/notifiche", produces = MediaType.APPLICATION_JSON_VALUE)
public class NotificheController {

    private static final Map<String, CategoriaNotifica> CATEGORIE = Arrays.stream(CategoriaNotifica.values())
            .collect(Collectors.toUnmodifiableMap(c -> c.name().toLowerCase(Locale.ROOT), Function.identity()));
    private static final Map<String, Boolean> SI_NO = Map.of("true", Boolean.TRUE, "false", Boolean.FALSE);

    private final ServizioNotifiche notifiche;

    /**
     * Collega le rotte al centro notifiche.
     *
     * @param notifiche caso d'uso del centro notifiche
     */
    public NotificheController(ServizioNotifiche notifiche) {
        this.notifiche = notifiche;
    }

    /**
     * Pagina delle notifiche dalla più recente.
     *
     * @param attore account in sessione
     * @param categoria {@code richieste}, {@code disponibilita}, {@code comunicazioni}, {@code monitoraggio}
     *        o {@code da_confermare}. Se assente, include tutte le categorie
     * @param nonLette {@code true} per le sole non lette
     * @param pagina numero della pagina, da zero
     * @param dimensione notifiche per pagina, al massimo {@value Paginazione#DIMENSIONE_MASSIMA}
     * @return pagina delle notifiche
     */
    @GetMapping
    public Pagina<Notifica> elenco(IdentitaAutenticata attore,
            @RequestParam(required = false) String categoria, @RequestParam(required = false) String nonLette,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        var parametri = new ParametriElenco();
        var filtro = new FiltroNotifiche(parametri.scelta("categoria", categoria, CATEGORIE),
                Boolean.TRUE.equals(parametri.scelta("nonLette", nonLette, SI_NO)));
        var paginazione = parametri.paginazione(pagina, dimensione);
        parametri.verifica();
        return notifiche.elenco(attore, filtro, paginazione);
    }

    /**
     * Numero delle notifiche non lette, per il contatore del pulsante.
     *
     * @param attore account in sessione
     * @return conteggio delle non lette
     */
    @GetMapping("/non-lette")
    public NonLette nonLette(IdentitaAutenticata attore) {
        return new NonLette(notifiche.nonLette(attore));
    }

    /**
     * Segna come letta una notifica dell'account.
     *
     * @param attore account in sessione
     * @param id notifica aperta
     * @return {@code 204}, oppure {@code 404} se la notifica non è dell'account
     */
    @PostMapping("/{id}/lettura")
    public ResponseEntity<ErroreApi> segnaLetta(IdentitaAutenticata attore, @PathVariable UUID id) {
        return notifiche.segnaLetta(attore, id)
                ? ResponseEntity.noContent().build()
                : ErroreApi.risposta(HttpStatus.NOT_FOUND, "Notifica non trovata");
    }

    /**
     * Segna come lette le notifiche non lette dell'account, di una categoria o di tutte.
     *
     * @param attore account in sessione
     * @param categoria categoria da segnare, assente per tutte
     * @param fino istante ISO-8601 della notifica più recente mostrata: quelle arrivate dopo restano non lette
     * @return numero di notifiche segnate
     */
    @PostMapping("/lettura")
    public Lette segnaTutteLette(IdentitaAutenticata attore, @RequestParam(required = false) String categoria,
            @RequestParam(required = false) String fino) {
        var parametri = new ParametriElenco();
        var scelta = parametri.scelta("categoria", categoria, CATEGORIE);
        parametri.verifica();
        return new Lette(notifiche.segnaTutteLette(attore, scelta, istante(fino)));
    }

    private static Instant istante(String valore) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(valore.strip());
        } catch (DateTimeParseException e) {
            throw new ParametriElencoNonValidiException(Map.of("fino", "Istante non valido"));
        }
    }

    /**
     * Contatore delle notifiche non lette.
     *
     * @param nonLette notifiche non lette dell'account
     */
    public record NonLette(long nonLette) {}

    /**
     * Esito della lettura di più notifiche.
     *
     * @param lette notifiche segnate come lette
     */
    public record Lette(int lette) {}
}
