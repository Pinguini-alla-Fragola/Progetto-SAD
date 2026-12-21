package it.unina.picus.comunicazioni.web;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.Riscontro;
import it.unina.picus.comunicazioni.interno.applicazione.ConsultazioneComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.RichiestaElenco;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.FileSalvato;
import it.unina.picus.comunicazioni.interno.dominio.InfoAllegato;
import it.unina.picus.comunicazioni.interno.dominio.TestoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.TipoAllegato;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Restituisce le comunicazioni: le inviate al Banco, le ricevute a OPT e Operatori, la singola comunicazione e i
 * suoi allegati a chi ha il permesso di vederli.
 */
@RestController
@RequestMapping(value = "/api/comunicazioni", produces = MediaType.APPLICATION_JSON_VALUE)
public class ConsultazioneComunicazioniController {

    /**
     * Una comunicazione come la mostra la pagina. La forma è quella già attesa da {@code communication-view.js}:
     * gli identificativi degli allegati in {@code allegati} e i loro dati in {@code dettagliAllegati}.
     *
     * @param id identificativo della comunicazione
     * @param titolo oggetto, se indicato
     * @param contenuto testo della comunicazione, come l'ha scritto il Banco (Markdown): solo nella lettura di una
     *                  comunicazione, assente negli elenchi, che mostrano l'anteprima
     * @param anteprima testo senza i segni della formattazione, su una riga, per le righe degli elenchi
     * @param inviataIl istante dell'invio
     * @param destinatariTipo tipo di destinatari scelto
     * @param destinatari numero di account che l'hanno ricevuta
     * @param allegati identificativi degli allegati
     * @param dettagliAllegati nome, tipo e dimensione di ogni allegato
     * @param confermataIl quando chi la consulta ne ha confermato la ricezione, se l'ha fatto
     * @param confermate destinatari che hanno confermato la ricezione: solo nell'elenco delle inviate del Banco,
     *                   assente altrove
     */
    public record ComunicazioneJson(UUID id, String titolo,
            @JsonInclude(JsonInclude.Include.NON_NULL) String contenuto, String anteprima, Instant inviataIl,
            String destinatariTipo, int destinatari, List<UUID> allegati, List<AllegatoJson> dettagliAllegati,
            Instant confermataIl, @JsonInclude(JsonInclude.Include.NON_NULL) Integer confermate) {

        /** La comunicazione completa. */
        static ComunicazioneJson da(ComunicazioneSalvata comunicazione) {
            return con(comunicazione, comunicazione.contenuto());
        }

        /** Una riga degli elenchi: fino a cento per pagina, ciascuna senza il testo completo. */
        static ComunicazioneJson perElenco(ComunicazioneSalvata comunicazione) {
            return con(comunicazione, null);
        }

        private static ComunicazioneJson con(ComunicazioneSalvata comunicazione, String contenuto) {
            String anteprima = TestoComunicazione.anteprima(comunicazione.contenuto(), comunicazione.formato());
            return new ComunicazioneJson(comunicazione.id(), comunicazione.titolo(), contenuto,
                    anteprima, comunicazione.inviataIl(), comunicazione.tipo().name(), comunicazione.destinatari(),
                    comunicazione.allegati().stream().map(InfoAllegato::id).toList(),
                    comunicazione.allegati().stream().map(AllegatoJson::da).toList(),
                    comunicazione.confermataIl(), comunicazione.confermate());
        }
    }

    /**
     * Dati di un allegato, senza il contenuto.
     *
     * @param id identificativo dell'allegato
     * @param nomeFile nome del file
     * @param tipoMime tipo del file
     * @param dimensione dimensione in byte
     */
    public record AllegatoJson(UUID id, String nomeFile, String tipoMime, long dimensione) {

        static AllegatoJson da(InfoAllegato allegato) {
            return new AllegatoJson(allegato.id(), allegato.nomeFile(), allegato.tipo().tipoMime(),
                    allegato.dimensioneByte());
        }
    }

    private final ConsultazioneComunicazioni consultazione;

    public ConsultazioneComunicazioniController(ConsultazioneComunicazioni consultazione) {
        this.consultazione = consultazione;
    }

    /**
     * Pagina delle comunicazioni inviate. Ricerca e filtri valgono su tutto lo storico: ogni parametro è
     * facoltativo e un valore non ammesso riceve {@code 400} sul suo parametro, come negli altri elenchi.
     */
    @GetMapping("/inviate")
    public Pagina<ComunicazioneJson> inviate(IdentitaAutenticata attore,
            @RequestParam(required = false) String testo, @RequestParam(required = false) String destinatari,
            @RequestParam(required = false) String allegati, @RequestParam(required = false) String genere,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        return consultazione.inviate(attore,
                new RichiestaElenco(testo, destinatari, allegati, null, genere, pagina, dimensione))
                .map(ComunicazioneJson::perElenco);
    }

    /** Pagina delle comunicazioni ricevute, con gli stessi parametri delle inviate più lo stato di ricezione. */
    @GetMapping("/ricevute")
    public Pagina<ComunicazioneJson> ricevute(IdentitaAutenticata attore,
            @RequestParam(required = false) String testo, @RequestParam(required = false) String destinatari,
            @RequestParam(required = false) String allegati, @RequestParam(required = false) String ricezione,
            @RequestParam(required = false) String pagina, @RequestParam(required = false) String dimensione) {
        return consultazione.ricevute(attore,
                new RichiestaElenco(testo, destinatari, allegati, ricezione, null, pagina, dimensione))
                .map(ComunicazioneJson::perElenco);
    }

    @GetMapping("/{comunicazioneId}")
    public ComunicazioneJson consulta(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId) {
        return ComunicazioneJson.da(consultazione.consulta(attore, comunicazioneId));
    }

    /**
     * Restituisce al Banco lo stato di ricezione per ciascun account destinatario dell'invio.
     *
     * @param attore identità verificata della sessione
     * @param comunicazioneId identificativo della comunicazione inviata
     * @return elenco con l'istante della prima conferma oppure il riscontro in attesa per ogni destinatario
     */
    @GetMapping("/{comunicazioneId}/riscontri")
    public List<Riscontro> riscontri(IdentitaAutenticata attore, @PathVariable UUID comunicazioneId) {
        return consultazione.elencoRiscontri(attore, comunicazioneId);
    }

    /**
     * Scarica un allegato. Il file arriva sempre come download, mai aperto dentro la pagina, e con il tipo
     * riconosciuto al momento dell'invio.
     */
    @GetMapping(value = "/allegati/{allegatoId}", produces = MediaType.ALL_VALUE)
    public ResponseEntity<byte[]> scarica(IdentitaAutenticata attore, @PathVariable UUID allegatoId) {
        FileSalvato file = consultazione.scarica(attore, allegatoId);
        byte[] contenuto = file.contenuto();
        MediaType tipo = file.tipo() == TipoAllegato.TESTO
                ? new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8)
                : MediaType.parseMediaType(file.tipo().tipoMime());
        return ResponseEntity.ok()
                .contentType(tipo)
                .contentLength(contenuto.length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.nomeFile(), StandardCharsets.UTF_8).build()
                                .toString())
                .body(contenuto);
    }
}
