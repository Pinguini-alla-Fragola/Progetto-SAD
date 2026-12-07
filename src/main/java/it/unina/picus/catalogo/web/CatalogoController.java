package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.interno.applicazione.ServizioGestioneCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraNonTrovataException;
import it.unina.picus.shared.ComandoSenzaCampiJson;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;
import java.util.Objects;

/**
 * Espone gli endpoint REST del modulo Catalogo per consultazione e gestione delle misure persistenti.
 *
 * <p>Delega la consultazione a {@link ConsultazioneCatalogoApi} e i comandi riservati al Banco a
 * {@link ServizioGestioneCatalogo}, senza introdurre logica di presentazione.</p>
 */
@RestController
@RequestMapping(value = "/api/catalogo", produces = MediaType.APPLICATION_JSON_VALUE)
public class CatalogoController {

    private final ConsultazioneCatalogoApi catalogo;
    private final ServizioGestioneCatalogo gestione;

    /**
     * Costruisce il controller collegando le capacità di consultazione e gestione catalogo.
     *
     * @param catalogo servizio di lettura di misure attive, storiche e comuni
     * @param gestione servizio applicativo per creazione, modifica e disattivazione delle misure
     */
    public CatalogoController(ConsultazioneCatalogoApi catalogo, ServizioGestioneCatalogo gestione) {
        this.catalogo = catalogo;
        this.gestione = gestione;
    }

    /**
     * Elenca le misure attive selezionabili nelle nuove richieste e offerte.
     *
     * @param attore sessione verificata: il parametro non è letto, ma la sua risoluzione richiede
     *               un account attivo e una sessione ancora valida
     * @return misure attive ordinate per codice
     */
    @GetMapping("/misure")
    public List<Misura> elencoMisureAttive(IdentitaAutenticata attore) {
        return catalogo.elencoMisureAttive();
    }

    /**
     * Elenca per il Banco tutte le misure del catalogo, comprese quelle disattivate.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @return elenco completo delle misure presenti in catalogo
     */
    @GetMapping("/misure/tutte")
    public List<Misura> elencoMisure(IdentitaAutenticata attore) {
        return gestione.elencoMisure(attore);
    }

    /** Limite di misure per consultazione in blocco. */
    private static final int MASSIMO_MISURE_IN_BLOCCO = 200;

    /**
     * Restituisce in una sola richiesta più misure, anche disattivate, per consultazione storica.
     * Gli identificativi sconosciuti sono omessi.
     *
     * @param attore identità autenticata corrente
     * @param ids identificativi stabili delle misure
     * @return misure trovate, nell'ordine richiesto
     */
    @GetMapping(value = "/misure", params = "ids")
    public List<Misura> consultaMisure(IdentitaAutenticata attore, @RequestParam List<Long> ids) {
        if (ids.size() > MASSIMO_MISURE_IN_BLOCCO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Troppe misure in una sola consultazione");
        }
        var trovate = catalogo.cercaMisure(ids);
        return ids.stream().distinct().map(trovate::get).filter(Objects::nonNull).toList();
    }

    /**
     * Restituisce i dati di una misura anche quando è stata disattivata, per consultazione storica.
     *
     * @param attore sessione verificata: il parametro non è letto, ma la sua risoluzione richiede
     *               un account attivo e una sessione ancora valida
     * @param id identificativo stabile della misura
     * @return dettaglio della misura trovata
     * @throws MisuraNonTrovataException se l'identificativo non corrisponde ad alcuna misura
     */
    @GetMapping("/misure/{id}")
    public Misura consultaMisura(IdentitaAutenticata attore, @PathVariable long id) {
        return catalogo.cercaMisura(id).orElseThrow(MisuraNonTrovataException::new);
    }

    /**
     * Crea una nuova misura attiva nel catalogo persistente su comando del Banco.
     * Il campo facoltativo {@code erogabileADistanza} assume il valore {@code false} se omesso.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param corpo proprietà JSON della nuova misura
     * @return risposta {@code 201 Created} con intestazione {@code Location} e misura creata
     */
    @PostMapping(value = "/misure", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Misura> creaMisura(IdentitaAutenticata attore, @RequestBody MisuraJson.Creazione corpo) {
        Misura creata = gestione.creaMisura(attore, corpo.dati());
        return ResponseEntity.created(URI.create("/api/catalogo/misure/" + creata.id())).body(creata);
    }

    /**
     * Sostituisce i dati aggiornabili di una misura conservandone l'identificativo.
     *
     * <p>Il corpo dichiara esplicitamente {@code erogabileADistanza} e {@code attiva}.
     * Con {@code attiva} a {@code false} la sostituzione disattiva la misura.
     * Impostare {@code attiva} a {@code true} riattiva una misura disattivata.
     * Per la sola disattivazione usare
     * {@code POST /api/catalogo/misure/{id}/disattivazione}.</p>
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param id identificativo stabile della misura da aggiornare
     * @param corpo proprietà JSON aggiornate della misura
     * @return misura aggiornata
     */
    @PutMapping(value = "/misure/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Misura aggiornaMisura(
            IdentitaAutenticata attore, @PathVariable long id, @RequestBody MisuraJson.Aggiornamento corpo) {
        return gestione.aggiornaMisura(attore, id, corpo.dati(), corpo.attiva());
    }

    /**
     * Disattiva una misura esistente per le nuove selezioni e conserva il riferimento storico.
     * Se la misura è già disattivata, restituisce il suo stato corrente.
     *
     * @param attore identità verificata del Banco di coordinamento
     * @param id identificativo stabile della misura da disattivare
     * @param corpo corpo opzionale che, se presente, deve essere un oggetto JSON vuoto
     * @return misura aggiornata con {@code attiva = false}
     */
    @PostMapping("/misure/{id}/disattivazione")
    public Misura disattivaMisura(
            IdentitaAutenticata attore,
            @PathVariable long id,
            @RequestBody(required = false) ComandoSenzaCampiJson corpo) {
        return gestione.disattivaMisura(attore, id);
    }

    /**
     * Elenca i comuni censiti nel catalogo.
     *
     * @param attore identità autenticata corrente
     * @return comuni ordinati per nome
     */
    @GetMapping("/comuni")
    public List<Comune> elencoComuni(IdentitaAutenticata attore) {
        return catalogo.elencoComuni();
    }
}
