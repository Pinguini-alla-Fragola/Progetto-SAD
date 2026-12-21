package it.unina.picus.utenze.web;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.LetturaFotoOpt;
import it.unina.picus.utenze.interno.applicazione.SediOptApi;
import it.unina.picus.utenze.interno.applicazione.SediOptApi.PosizioneOpt;

/** Dati con cui la mappa del Banco colloca le OPT: posizione della sede e foto profilo. */
@RestController
@RequestMapping("/api/erogatori/opt")
class PosizioniErogatoriController {

    /**
     * Tetto alle OPT di una sola richiesta. Cento UUID fanno un URL di circa 4 KB, entro il limite di 8 KB di Tomcat
     * per riga e header; il browser ne chiede 40 alla volta e unisce i blocchi.
     */
    static final int MASSIMO_ID = 100;

    private final SediOptApi sedi;
    private final LetturaFotoOpt foto;

    PosizioniErogatoriController(SediOptApi sedi, LetturaFotoOpt foto) {
        this.sedi = sedi;
        this.foto = foto;
    }

    /**
     * Posizioni delle OPT indicate, lette in una sola query.
     *
     * @param banco identità del Banco
     * @param ids OPT da collocare, ripetendo il parametro {@code id}
     * @return posizioni delle OPT attive tra quelle indicate
     */
    @GetMapping(value = "/posizioni", produces = MediaType.APPLICATION_JSON_VALUE)
    List<PosizioneOpt> posizioni(IdentitaAutenticata banco, @RequestParam(name = "id", required = false) List<UUID> ids) {
        if (ids != null && ids.size() > MASSIMO_ID) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Troppe OPT in una sola richiesta");
        }
        return sedi.posizioniOpt(banco, ids == null ? Set.of() : new LinkedHashSet<>(ids));
    }

    /**
     * Foto profilo di un'OPT. L'indirizzo contiene la versione: quando cambia la foto cambia anche l'indirizzo,
     * quindi il browser può conservare ogni versione a lungo senza riconvalidarla.
     *
     * @param attore Banco oppure l'OPT stessa
     * @param id OPT
     * @param versione versione della foto attesa dal chiamante
     * @return immagine, oppure 404 se l'OPT non ha una foto
     */
    @GetMapping("/{id}/foto")
    ResponseEntity<byte[]> foto(IdentitaAutenticata attore, @PathVariable UUID id,
            @RequestParam(name = "v", required = false) Long versione) {
        return foto.leggi(attore, id)
                .map(foto -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(foto.tipoMime()))
                        .cacheControl(versione != null && versione == foto.versione()
                                ? CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable()
                                : CacheControl.noCache().cachePrivate())
                        .eTag("\"" + foto.versione() + "\"")
                        .header("X-Content-Type-Options", "nosniff")
                        .header("Content-Security-Policy", "default-src 'none'; sandbox")
                        .body(foto.contenuto()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
