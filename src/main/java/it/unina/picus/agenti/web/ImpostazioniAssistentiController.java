package it.unina.picus.agenti.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.agenti.interno.applicazione.ImpostazioneAssistentiCambiataException;
import it.unina.picus.agenti.interno.applicazione.ServizioAssistentiBanco;
import it.unina.picus.agenti.interno.applicazione.ServizioAssistentiBanco.AmmessoConCollegati;
import it.unina.picus.agenti.interno.applicazione.ServizioAssistentiBanco.CollegatoConAccount;
import it.unina.picus.agenti.interno.applicazione.ServizioAssistentiBanco.FiltroCollegati;
import it.unina.picus.agenti.interno.applicazione.ServizioAssistentiBanco.Riepilogo;
import it.unina.picus.agenti.interno.applicazione.ServizioAssistentiBanco.TentativoConAccount;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneConferma;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.agenti.interno.dominio.ModalitaConferma;
import it.unina.picus.shared.ErroreApi;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Impostazioni del Banco sugli assistenti AI, dalle impostazioni sbloccate: un interruttore per ruolo, spento finché
 * il Banco non lo accende, gli assistenti ammessi con il loro interruttore, i tentativi da decidere, dove si
 * confermano le azioni e, nella scheda Logs, chi ha collegato un assistente.
 */
@RestController
@RequestMapping(value = ImpostazioniAssistentiController.PERCORSO, produces = MediaType.APPLICATION_JSON_VALUE)
class ImpostazioniAssistentiController {

    static final String PERCORSO = "/api/assistenti/impostazioni";

    private final ServizioImpostazioniAssistenti servizio;
    private final ServizioAssistentiBanco banco;

    ImpostazioniAssistentiController(ServizioImpostazioniAssistenti servizio, ServizioAssistentiBanco banco) {
        this.servizio = servizio;
        this.banco = banco;
    }

    @GetMapping("/riepilogo")
    RiepilogoJson riepilogo(IdentitaAutenticata attore) {
        return RiepilogoJson.da(banco.riepilogo(attore));
    }

    @GetMapping("/ruoli/{ruolo}")
    RuoloJson ruolo(@PathVariable RuoloUtente ruolo, IdentitaAutenticata attore) {
        return servizio.ruoli(attore).stream().filter(impostazione -> impostazione.ruolo() == ruolo)
                .findFirst().map(RuoloJson::da).orElseThrow();
    }

    @PutMapping(value = "/ruoli/{ruolo}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> aggiornaRuolo(@PathVariable RuoloUtente ruolo, @RequestBody ModificaRuoloJson corpo,
            IdentitaAutenticata attore) {
        if (corpo.attivi() == null) {
            return nonValida("attivi", ModificaRuoloJson.BOOLEANO);
        }
        if (corpo.versioneRecord() == null || corpo.versioneRecord() < 0) {
            return nonValida("versioneRecord", ModificaRuoloJson.REVISIONE);
        }
        return ResponseEntity.ok(RuoloJson.da(servizio.aggiornaRuolo(attore, ruolo, corpo.attivi(),
                corpo.versioneRecord())));
    }

    @GetMapping("/domini")
    List<DominioJson> domini(IdentitaAutenticata attore) {
        return ammessi(attore);
    }

    @PostMapping(value = "/domini", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> aggiungiDominio(@RequestBody NuovoDominioJson corpo, IdentitaAutenticata attore) {
        if (corpo.dominio() == null || corpo.dominio().isBlank()) {
            return nonValida("dominio", NuovoDominioJson.MESSAGGIO);
        }
        try {
            servizio.aggiungiDominio(attore, corpo.dominio());
            return ResponseEntity.ok(ammessi(attore));
        } catch (IllegalArgumentException e) {
            return nonValida("dominio", e.getMessage());
        }
    }

    @DeleteMapping("/domini/{host}")
    List<DominioJson> togliDominio(@PathVariable String host, IdentitaAutenticata attore) {
        servizio.togliDominio(attore, host);
        return ammessi(attore);
    }

    @PutMapping(value = "/ammessi/{host}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> impostaAmmesso(@PathVariable String host, @RequestBody AmmessoAccesoJson corpo,
            IdentitaAutenticata attore) {
        if (corpo.attivo() == null) {
            return nonValida("attivo", AmmessoAccesoJson.MESSAGGIO);
        }
        String salvato = servizio.impostaAmmesso(attore, host, corpo.attivo()).host();
        return ResponseEntity.ok(ammessi(attore).stream().filter(d -> d.host().equals(salvato)).findFirst()
                .orElseThrow());
    }

    @PostMapping("/tentativi/{id}/ammissione")
    RiepilogoJson ammettiTentativo(@PathVariable UUID id, IdentitaAutenticata attore) {
        servizio.ammettiTentativo(attore, id);
        return RiepilogoJson.da(banco.riepilogo(attore));
    }

    @PostMapping("/tentativi/{id}/rifiuto")
    RiepilogoJson ignoraTentativo(@PathVariable UUID id, IdentitaAutenticata attore) {
        servizio.ignoraTentativo(attore, id);
        return RiepilogoJson.da(banco.riepilogo(attore));
    }

    @PutMapping(value = "/conferma", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> aggiornaConferma(@RequestBody ModificaConfermaJson corpo, IdentitaAutenticata attore) {
        if (corpo.modalita() == null) {
            return nonValida("modalita", ModificaConfermaJson.MESSAGGIO_MODALITA);
        }
        if (corpo.versioneRecord() == null || corpo.versioneRecord() < 0) {
            return nonValida("versioneRecord", ModificaRuoloJson.REVISIONE);
        }
        return ResponseEntity.ok(ConfermaJson.da(servizio.aggiornaConferma(attore, corpo.modalita(),
                corpo.versioneRecord())));
    }

    @GetMapping("/collegamenti")
    CollegatiJson collegamenti(@RequestParam(required = false) String testo,
            @RequestParam(required = false) RuoloUtente ruolo, @RequestParam(required = false) String assistente,
            IdentitaAutenticata attore) {
        String host = assistente == null || assistente.isBlank() ? null : assistente.strip();
        ServizioAssistentiBanco.Collegati collegati = banco.collegati(attore, new FiltroCollegati(ruolo, host, testo));
        return new CollegatiJson(collegati.collegamenti().stream().map(CollegatoJson::da).toList(),
                collegati.perRuolo(), collegati.perAssistente());
    }

    @DeleteMapping("/collegamenti/{id}")
    ResponseEntity<Void> scollega(@PathVariable String id, IdentitaAutenticata attore) {
        banco.scollega(attore, id);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ImpostazioneAssistentiCambiataException.class)
    ResponseEntity<ErroreApi> cambiata(ImpostazioneAssistentiCambiataException ex) {
        return ErroreApi.risposta(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ErroreApi> nonTrovato() {
        return ErroreApi.risposta(HttpStatus.NOT_FOUND, "Non c'è più: aggiorna la pagina.");
    }

    private List<DominioJson> ammessi(IdentitaAutenticata attore) {
        return banco.riepilogo(attore).ammessi().stream().map(DominioJson::da).toList();
    }

    private static ResponseEntity<ErroreApi> nonValida(String campo, String messaggio) {
        return ErroreApi.risposta(HttpStatus.BAD_REQUEST, "Controlla l'impostazione", Map.of(campo, messaggio));
    }

    /**
     * Interruttore di un ruolo.
     *
     * @param attivi {@code true} per accendere gli assistenti del ruolo
     * @param versioneRecord revisione letta
     */
    @JsonRigoroso(campo = "assistenti", messaggio = "Usa solo i campi attivi e versioneRecord.")
    record ModificaRuoloJson(@FormatoJson(ModificaRuoloJson.BOOLEANO) Boolean attivi,
            @FormatoJson(ModificaRuoloJson.REVISIONE) Long versioneRecord) {

        static final String BOOLEANO = "Indica se gli assistenti del ruolo sono accesi.";
        static final String REVISIONE = "Indica la revisione letta, come intero non negativo.";
    }

    /**
     * Dominio da ammettere.
     *
     * @param dominio nome di dominio, per esempio {@code assistente.example}
     */
    @JsonRigoroso(campo = "dominio", messaggio = "Usa solo il campo dominio.")
    record NuovoDominioJson(@FormatoJson(NuovoDominioJson.MESSAGGIO) String dominio) {

        static final String MESSAGGIO = "Scrivi il dominio dell'assistente, per esempio assistente.example.";
    }

    /**
     * @param ruolo ruolo
     * @param attivi se gli assistenti del ruolo sono accesi
     * @param versioneRecord revisione da indicare per cambiarlo
     * @param aggiornataIl ultima modifica; {@code null} se vale quella iniziale
     */
    record RuoloJson(RuoloUtente ruolo, boolean attivi, long versioneRecord, Instant aggiornataIl) {

        static RuoloJson da(ImpostazioneRuolo impostazione) {
            return new RuoloJson(impostazione.ruolo(), impostazione.attivi(), impostazione.versioneRecord(),
                    impostazione.aggiornataIl());
        }
    }

    /**
     * Assistente ammesso acceso o spento.
     *
     * @param attivo {@code true} per accenderlo
     */
    @JsonRigoroso(campo = "assistente", messaggio = "Usa solo il campo attivo.")
    record AmmessoAccesoJson(@FormatoJson(AmmessoAccesoJson.MESSAGGIO) Boolean attivo) {

        static final String MESSAGGIO = "Indica se l'assistente è acceso.";
    }

    /**
     * Dove si confermano le azioni.
     *
     * @param modalita {@code CHAT} o {@code PICUS}
     * @param versioneRecord revisione letta
     */
    @JsonRigoroso(campo = "conferma", messaggio = "Usa solo i campi modalita e versioneRecord.")
    record ModificaConfermaJson(@FormatoJson(ModificaConfermaJson.MESSAGGIO_MODALITA) ModalitaConferma modalita,
            @FormatoJson(ModificaRuoloJson.REVISIONE) Long versioneRecord) {

        static final String MESSAGGIO_MODALITA = "Scegli CHAT o PICUS.";
    }

    /**
     * @param host dominio ammesso
     * @param nome nome dell'assistente; {@code null} se non noto
     * @param attivo se il Banco lo tiene acceso
     * @param collegati collegamenti attivi
     * @param aggiuntoIl quando il Banco l'ha ammesso
     */
    record DominioJson(String host, String nome, boolean attivo, long collegati, Instant aggiuntoIl) {

        static DominioJson da(AmmessoConCollegati ammesso) {
            DominioAmmesso dominio = ammesso.ammesso();
            return new DominioJson(dominio.host(), dominio.nome(), dominio.attivo(), ammesso.collegati(),
                    dominio.aggiuntoIl());
        }
    }

    /**
     * @param ruolo ruolo
     * @param attivi se gli assistenti del ruolo sono accesi
     * @param versioneRecord revisione da indicare per cambiarlo
     * @param aggiornataIl ultima modifica
     * @param collegati assistenti collegati dagli account del ruolo
     */
    record RuoloConCollegatiJson(RuoloUtente ruolo, boolean attivi, long versioneRecord, Instant aggiornataIl,
            long collegati) {}

    /**
     * @param id identificativo e nome visualizzato di un account
     * @param nome nome visualizzato
     */
    record AccountJson(UUID id, String nome) {}

    /**
     * @param id tentativo
     * @param host dominio dell'assistente
     * @param nome nome dichiarato; {@code null} se non letto
     * @param account chi ha provato
     * @param ruolo ruolo di chi ha provato
     * @param tentatoIl ultimo tentativo
     */
    record TentativoJson(UUID id, String host, String nome, AccountJson account, RuoloUtente ruolo,
            Instant tentatoIl) {

        static TentativoJson da(TentativoConAccount conAccount) {
            var t = conAccount.tentativo();
            return new TentativoJson(t.id(), t.host(), t.clientNome(),
                    new AccountJson(t.accountId(), conAccount.account()), t.ruolo(), t.tentatoIl());
        }
    }

    /**
     * @param modalita dove si confermano le azioni
     * @param versioneRecord revisione da indicare per cambiarla
     */
    record ConfermaJson(ModalitaConferma modalita, long versioneRecord) {

        static ConfermaJson da(ImpostazioneConferma conferma) {
            return new ConfermaJson(conferma.modalita(), conferma.versioneRecord());
        }
    }

    /**
     * @param ruoli interruttori per ruolo
     * @param ammessi assistenti ammessi
     * @param tentativi tentativi da decidere
     * @param conferma dove si confermano le azioni
     */
    record RiepilogoJson(List<RuoloConCollegatiJson> ruoli, List<DominioJson> ammessi, List<TentativoJson> tentativi,
            ConfermaJson conferma) {

        static RiepilogoJson da(Riepilogo riepilogo) {
            return new RiepilogoJson(riepilogo.ruoli().stream().map(r -> {
                ImpostazioneRuolo i = r.impostazione();
                return new RuoloConCollegatiJson(i.ruolo(), i.attivi(), i.versioneRecord(), i.aggiornataIl(),
                        r.collegati());
            }).toList(), riepilogo.ammessi().stream().map(DominioJson::da).toList(),
                    riepilogo.tentativi().stream().map(TentativoJson::da).toList(),
                    ConfermaJson.da(riepilogo.conferma()));
        }
    }

    /**
     * @param nome nome dell'assistente
     * @param host dominio
     */
    record AssistenteJson(String nome, String host) {}

    /**
     * Un assistente collegato, nella scheda Logs del Banco.
     *
     * @param id collegamento
     * @param account account che l'ha collegato
     * @param ruolo ruolo dell'account al collegamento
     * @param assistente nome e dominio
     * @param permessi permessi concessi
     * @param azioni se può preparare azioni
     * @param collegatoIl consenso
     * @param ultimoUsoIl ultima chiamata; {@code null} se mai
     * @param scadeIl scadenza se non lo usa più
     */
    record CollegatoJson(String id, AccountJson account, RuoloUtente ruolo, AssistenteJson assistente,
            List<String> permessi, boolean azioni, Instant collegatoIl, Instant ultimoUsoIl, Instant scadeIl) {

        static CollegatoJson da(CollegatoConAccount conAccount) {
            Collegamento c = conAccount.collegamento();
            return new CollegatoJson(c.id(), new AccountJson(c.accountId(), conAccount.account()), c.ruolo(),
                    new AssistenteJson(conAccount.assistente(), c.clientHost()),
                    c.ambiti().stream().sorted().map(Ambito::descrizione).toList(),
                    c.ambiti().contains(Ambito.AZIONI), c.creatoIl(), c.ultimoUsoIl(), c.scadeIl());
        }
    }

    /**
     * @param collegamenti collegamenti filtrati
     * @param perRuolo collegati per ruolo
     * @param perAssistente collegati per dominio
     */
    record CollegatiJson(List<CollegatoJson> collegamenti, Map<RuoloUtente, Long> perRuolo,
            Map<String, Long> perAssistente) {}
}
