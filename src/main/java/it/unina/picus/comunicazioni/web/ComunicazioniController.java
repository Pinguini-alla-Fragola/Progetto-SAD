package it.unina.picus.comunicazioni.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import it.unina.picus.comunicazioni.interno.applicazione.AccountSelezionabile;
import it.unina.picus.comunicazioni.interno.applicazione.ComandoInvioComunicazione;
import it.unina.picus.comunicazioni.interno.applicazione.ComunicazioneInviata;
import it.unina.picus.comunicazioni.interno.applicazione.DatiComunicazioneNonValidiException;
import it.unina.picus.comunicazioni.interno.applicazione.InvioComunicazioni;
import it.unina.picus.comunicazioni.interno.applicazione.NotificheComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.AllegatoRicevuto;
import it.unina.picus.comunicazioni.interno.dominio.CampoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RegolaAllegati;
import it.unina.picus.comunicazioni.interno.dominio.RegolaContenuto;
import it.unina.picus.comunicazioni.interno.dominio.RegolaDestinatari;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.shared.Testo;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Riceve l'invio delle comunicazioni del Banco, l'anteprima del testo, l'elenco degli account da scegliere per un
 * gruppo e la richiesta del contatore da confermare. I nomi dei campi sono quelli del modulo della pagina del Banco. La lettura delle
 * comunicazioni è in {@link ConsultazioneComunicazioniController}.
 */
@RestController
@RequestMapping(value = "/api/comunicazioni", produces = MediaType.APPLICATION_JSON_VALUE)
public class ComunicazioniController {

    /**
     * Campi del modulo di invio così come li manda il browser in JSON, senza allegati. Il tipo di ogni campo lo
     * controlla il lettore rigoroso condiviso: un booleano o un numero non diventa un testo in silenzio. Il numero
     * degli account del gruppo e la loro lettura restano regole del dominio.
     *
     * @param titolo oggetto facoltativo
     * @param contenuto testo della comunicazione
     * @param destinatariTipo tipo di destinatari scelto
     * @param gruppo identificativi degli account scelti, solo per l'invio a un gruppo
     * @param genere {@code COMUNICAZIONE} o {@code PROMEMORIA}; se manca è una comunicazione
     */
    @JsonRigoroso(campo = "comunicazione", messaggio = "Sono ammessi solo i campi del modulo")
    public record NuovaComunicazioneJson(
            @FormatoJson(NuovaComunicazioneJson.TESTO) String titolo,
            @FormatoJson(NuovaComunicazioneJson.TESTO) String contenuto,
            @FormatoJson(NuovaComunicazioneJson.TESTO) String destinatariTipo,
            @FormatoJson(RegolaDestinatari.MESSAGGIO_GRUPPO_ILLEGGIBILE) List<String> gruppo,
            @FormatoJson(NuovaComunicazioneJson.TESTO) String genere) {

        static final String TESTO = "Il campo deve contenere un testo";

        ComandoInvioComunicazione comando() {
            return new ComandoInvioComunicazione(titolo, contenuto, destinatariTipo, gruppo, List.of(), genere);
        }
    }

    /**
     * Ciò che il browser riceve dopo l'invio.
     *
     * @param id identificativo della comunicazione
     * @param titolo oggetto, se indicato
     * @param inviataIl istante dell'invio
     * @param destinatariTipo tipo di destinatari scelto
     * @param destinatari numero di account che l'hanno ricevuta
     */
    public record ComunicazioneInviataJson(UUID id, String titolo, Instant inviataIl, String destinatariTipo,
            int destinatari) {

        static ComunicazioneInviataJson da(ComunicazioneInviata inviata) {
            return new ComunicazioneInviataJson(inviata.id(), inviata.titolo(), inviata.inviataIl(),
                    inviata.tipo().name(), inviata.destinatari());
        }
    }

    /**
     * Account che il Banco può scegliere per un gruppo.
     *
     * @param id identificativo dell'account
     * @param nome nome mostrato
     * @param tipo {@code OPT} o {@code OPERATORE}
     * @param comune comune della sede o del territorio, {@code null} se non è noto
     */
    public record AccountJson(UUID id, String nome, RuoloUtente tipo, String comune) {

        static AccountJson da(AccountSelezionabile account) {
            return new AccountJson(account.id(), account.nome(), account.tipo(), account.comune());
        }
    }

    /**
     * Testo del modulo da vedere in anteprima, prima dell'invio.
     *
     * @param contenuto testo scritto nel modulo, in Markdown
     */
    @JsonRigoroso(campo = CampoComunicazione.CONTENUTO, messaggio = "Sono ammessi solo i campi del modulo")
    public record AnteprimaJson(@FormatoJson(NuovaComunicazioneJson.TESTO) String contenuto) {}

    /**
     * Il testo come lo leggeranno i destinatari.
     *
     * @param html HTML reso sicuro dal server, lo stesso della pagina della comunicazione; vuoto se il testo manca
     * @param collegamentiNonValidi testo dei collegamenti senza un indirizzo {@code http}, {@code https} o
     *         {@code mailto}: i destinatari li leggeranno come testo semplice
     */
    public record TestoFormattatoJson(String html, List<String> collegamentiNonValidi) {}

    /**
     * Numero di comunicazioni ricevute che aspettano la conferma.
     *
     * @param daConfermare quante sono
     */
    public record DaConfermareJson(long daConfermare) {}

    /** Nome della parte JSON che porta i campi del modulo nell'invio con allegati. */
    static final String PARTE_DATI = "dati";

    private final InvioComunicazioni invio;
    private final NotificheComunicazioni notifiche;

    public ComunicazioniController(InvioComunicazioni invio, NotificheComunicazioni notifiche) {
        this.invio = invio;
        this.notifiche = notifiche;
    }

    /** Invio in JSON, senza allegati. Risponde {@code 201}. */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ComunicazioneInviataJson> invia(IdentitaAutenticata attore,
            @RequestBody NuovaComunicazioneJson corpo) {
        ComunicazioneInviata inviata = invio.invia(attore, corpo.comando());
        return ResponseEntity.status(HttpStatus.CREATED).body(ComunicazioneInviataJson.da(inviata));
    }

    /**
     * Invio dal modulo della pagina, con eventuali allegati. I campi arrivano tutti insieme nella parte JSON
     * {@code dati}, con la stessa forma e gli stessi controlli dell'invio senza allegati: così anche un gruppo di
     * {@value RegolaDestinatari#MASSIMO_GRUPPO} account occupa una sola parte della richiesta, e le parti restano al
     * massimo una più i file. Il numero di file si controlla prima di leggerne il contenuto. Risponde {@code 201}.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ComunicazioneInviataJson> inviaConAllegati(IdentitaAutenticata attore,
            @RequestPart(PARTE_DATI) NuovaComunicazioneJson dati,
            @RequestPart(name = CampoComunicazione.ALLEGATI, required = false) List<MultipartFile> files) {
        ComandoInvioComunicazione comando = dati.comando().conAllegati(allegati(files));
        ComunicazioneInviata inviata = invio.invia(attore, comando);
        return ResponseEntity.status(HttpStatus.CREATED).body(ComunicazioneInviataJson.da(inviata));
    }

    /**
     * Anteprima del testo per la scheda «Anteprima» del modulo: lo stesso HTML della pagina della comunicazione, senza
     * salvare nulla. Un testo oltre il limite dell'invio riceve lo stesso errore dell'invio.
     */
    @PostMapping(value = "/anteprima", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TestoFormattatoJson anteprima(@RequestBody AnteprimaJson corpo) {
        String contenuto = corpo.contenuto();
        if (contenuto != null && Testo.lunghezza(contenuto) > RegolaContenuto.LUNGHEZZA_MAX_CONTENUTO) {
            throw new DatiComunicazioneNonValidiException(
                    Map.of(CampoComunicazione.CONTENUTO, RegolaContenuto.MESSAGGIO_TESTO_LUNGO));
        }
        TestoComunicazione.Resa resa = TestoComunicazione.rendi(contenuto);
        return new TestoFormattatoJson(resa.html(), resa.collegamentiNonValidi());
    }

    /** Senza {@code tipo}, OPT e operatori attivi in un solo elenco: ricerca e filtri li applica la pagina. */
    @GetMapping("/destinatari")
    public List<AccountJson> selezionabili(IdentitaAutenticata attore,
            @RequestParam(required = false) String tipo) {
        return invio.selezionabili(attore, tipo).stream().map(AccountJson::da).toList();
    }

    @GetMapping("/da-confermare")
    public DaConfermareJson daConfermare(IdentitaAutenticata attore) {
        return new DaConfermareJson(notifiche.daConfermare(attore));
    }

    /** Converte i file ricevuti; un campo file lasciato vuoto dal browser non conta come allegato. */
    private static List<AllegatoRicevuto> allegati(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        List<MultipartFile> scelti = files.stream()
                .filter(file -> !(file.isEmpty() && (file.getOriginalFilename() == null
                        || file.getOriginalFilename().isEmpty())))
                .toList();
        if (scelti.size() > RegolaAllegati.MASSIMO_ALLEGATI) {
            throw new DatiComunicazioneNonValidiException(
                    Map.of(CampoComunicazione.ALLEGATI, RegolaAllegati.MESSAGGIO_TROPPI_ALLEGATI));
        }
        return scelti.stream().map(ComunicazioniController::allegato).toList();
    }

    private static AllegatoRicevuto allegato(MultipartFile file) {
        try {
            return new AllegatoRicevuto(file.getOriginalFilename(), file.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
