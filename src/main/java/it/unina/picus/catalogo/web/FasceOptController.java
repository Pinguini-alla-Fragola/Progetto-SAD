package it.unina.picus.catalogo.web;

import it.unina.picus.catalogo.api.CalendarioOffertaApi;
import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Occorrenza;
import it.unina.picus.catalogo.api.GestioneFasceOptApi;
import it.unina.picus.catalogo.interno.dominio.DatiFasciaNonValidiException;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Adattatore REST delle fasce di disponibilità delle OPT (#264): la OPT gestisce le proprie, la OPT e il Banco
 * consultano fasce e calendario. Gli errori sono tradotti da {@link ErroriFasce}.
 */
@RestController
@RequestMapping(value = "/api/catalogo/offerte-opt", produces = MediaType.APPLICATION_JSON_VALUE)
public class FasceOptController {
    /** Dimensione massima del corpo di una fascia: un oggetto con sette campi brevi. */
    private static final int LIMITE_CORPO = 4096;
    private static final Map<String, String> CORPO_NON_VALIDO =
            Map.of("fascia", "Invia la fascia come oggetto JSON con campi non ripetuti");

    private final GestioneFasceOptApi gestione;
    private final CalendarioOffertaApi calendario;
    private final ObjectReader lettore;

    /**
     * Collega l'adattatore ai casi d'uso delle fasce.
     *
     * @param gestione comandi della OPT sulle proprie fasce
     * @param calendario consultazione di fasce e occorrenze
     * @param json configurazione JSON dell'applicazione
     */
    public FasceOptController(GestioneFasceOptApi gestione, CalendarioOffertaApi calendario, JsonMapper json) {
        this.gestione = gestione;
        this.calendario = calendario;
        this.lettore = json.reader().with(
                DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    /**
     * Elenca le fasce della OPT per le offerte correnti di misure attive.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param optId OPT da consultare
     * @param misuraId misura offerta, facoltativa
     * @return fasce ordinate per misura e orario
     */
    @GetMapping("/{optId}/fasce")
    public List<FasciaJson> elenco(IdentitaAutenticata attore, @PathVariable UUID optId,
            @RequestParam(required = false) Long misuraId) {
        return calendario.elencoFasce(attore, optId, misuraId).stream().map(FasciaJson::di).toList();
    }

    /**
     * Calcola le occorrenze delle fasce di una misura nel periodo indicato.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param optId OPT da consultare
     * @param misuraId misura offerta
     * @param dal primo giorno {@code AAAA-MM-GG}, predefinito oggi
     * @param al ultimo giorno {@code AAAA-MM-GG}, predefinito dopo quattro settimane
     * @return occorrenze ordinate per inizio
     */
    @GetMapping("/{optId}/occorrenze")
    public List<Occorrenza> occorrenze(IdentitaAutenticata attore, @PathVariable UUID optId,
            @RequestParam long misuraId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate al) {
        return calendario.occorrenze(attore, optId, misuraId, dal, al);
    }

    /**
     * Aggiunge una fascia a una misura offerta dalla OPT autenticata.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param misuraId misura offerta
     * @param ingresso corpo JSON della fascia
     * @return fascia salvata
     * @throws IOException se la lettura del corpo si interrompe
     */
    @PostMapping(value = "/misure/{misuraId}/fasce", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public FasciaJson aggiungi(IdentitaAutenticata attore, @PathVariable long misuraId, InputStream ingresso)
            throws IOException {
        return FasciaJson.di(gestione.aggiungiFascia(attore, misuraId, leggi(ingresso)));
    }

    /**
     * Sostituisce i dati di una fascia della OPT autenticata.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param misuraId misura offerta
     * @param fasciaId fascia da modificare
     * @param ingresso corpo JSON della fascia
     * @return fascia aggiornata
     * @throws IOException se la lettura del corpo si interrompe
     */
    @PutMapping(value = "/misure/{misuraId}/fasce/{fasciaId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FasciaJson modifica(IdentitaAutenticata attore, @PathVariable long misuraId, @PathVariable long fasciaId,
            InputStream ingresso) throws IOException {
        return FasciaJson.di(gestione.modificaFascia(attore, misuraId, fasciaId, leggi(ingresso)));
    }

    /**
     * Rimuove una fascia della OPT autenticata.
     *
     * @param attore identità verificata ricavata dalla sessione
     * @param misuraId misura offerta
     * @param fasciaId fascia da rimuovere
     */
    @DeleteMapping("/misure/{misuraId}/fasce/{fasciaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rimuovi(IdentitaAutenticata attore, @PathVariable long misuraId, @PathVariable long fasciaId) {
        gestione.rimuoviFascia(attore, misuraId, fasciaId);
    }

    /** Legge al più {@value #LIMITE_CORPO} byte e rifiuta chiavi ripetute e contenuto dopo l'oggetto. */
    private DatiFascia leggi(InputStream ingresso) throws IOException {
        byte[] corpo = ingresso.readNBytes(LIMITE_CORPO + 1);
        if (corpo.length > LIMITE_CORPO) {
            throw new DatiFasciaNonValidiException(CORPO_NON_VALIDO);
        }
        try {
            return LettoreFascia.leggi(lettore.readTree(corpo));
        } catch (JacksonException ex) {
            throw new DatiFasciaNonValidiException(CORPO_NON_VALIDO);
        }
    }
}
