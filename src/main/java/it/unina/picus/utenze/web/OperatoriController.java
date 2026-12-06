package it.unina.picus.utenze.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.ComandoCreaOperatore;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.applicazione.CreazioneOperatori;
import it.unina.picus.utenze.interno.applicazione.OperatoreCreato;
import it.unina.picus.utenze.interno.dominio.CampoOperatore;

/** Riceve la richiesta con cui il Banco crea l'account personale di un Operatore. */
@RestController
@RequestMapping(value = "/api/utenze/operatori", produces = MediaType.APPLICATION_JSON_VALUE)
class OperatoriController {

    /**
     * Campi del modulo così come li invia il browser. Il tipo di ogni campo lo controlla il lettore rigoroso
     * condiviso: un booleano non diventa il testo "true" e un numero come {@code 1.5} non viene troncato. Gli errori
     * usano i nomi dei campi della pagina, {@code comune} e {@code tipo}.
     *
     * @param nome nome dell'operatore
     * @param cognome cognome dell'operatore
     * @param codiceFiscale codice fiscale
     * @param dataNascita data di nascita, nel formato {@code AAAA-MM-GG}
     * @param luogoNascitaCodice codice catastale del comune o dello Stato di nascita, dal catalogo dei luoghi
     * @param sesso sesso anagrafico, {@code M} o {@code F}: serve solo a verificare il codice fiscale e non si salva
     * @param email email personale
     * @param telefono telefono
     * @param comuneCodice codice del comune del catalogo
     * @param tipologia tipologia dell'erogatore
     * @param misure identificativi delle misure erogate
     * @param centroPicus vero se l'operatore lavora in un centro PICUS; se manca è falso
     */
    @JsonRigoroso(campo = "operatore", messaggio = "Sono ammessi solo i campi del modulo")
    public record NuovoOperatoreJson(
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_TESTO) String nome,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_TESTO) String cognome,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_TESTO) String codiceFiscale,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_TESTO) String dataNascita,
            @FormatoJson(value = NuovoOperatoreJson.MESSAGGIO_TESTO, campo = CampoOperatore.LUOGO_NASCITA)
            String luogoNascitaCodice,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_TESTO) String sesso,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_TESTO) String email,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_TESTO) String telefono,
            @FormatoJson(value = NuovoOperatoreJson.MESSAGGIO_TESTO, campo = CampoOperatore.COMUNE) String comuneCodice,
            @FormatoJson(value = NuovoOperatoreJson.MESSAGGIO_TESTO, campo = CampoOperatore.TIPOLOGIA) String tipologia,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_MISURE) List<Long> misure,
            @FormatoJson(NuovoOperatoreJson.MESSAGGIO_SCELTA) Boolean centroPicus) {

        static final String MESSAGGIO_TESTO = "Il campo deve contenere un testo";
        static final String MESSAGGIO_MISURE = "Seleziona le misure tramite il loro identificativo numerico";
        static final String MESSAGGIO_SCELTA = "Il campo deve valere vero o falso";

        ComandoCreaOperatore comando() {
            return new ComandoCreaOperatore(nome, cognome, codiceFiscale, dataNascita, luogoNascitaCodice, sesso,
                    email, telefono, comuneCodice, tipologia, misure == null ? List.of() : misure, Boolean.TRUE.equals(centroPicus));
        }
    }

    /**
     * Ciò che il browser riceve dopo la creazione, con l'esito dell'invio del link: il token non esce mai dal
     * server.
     */
    public record OperatoreCreatoJson(UUID id, String nomeVisualizzato, String email, String stato,
            boolean invitoInviato, boolean erroreInvio, String messaggio) {

        static OperatoreCreatoJson da(OperatoreCreato creato, Esito esito) {
            return new OperatoreCreatoJson(creato.id(), creato.nomeVisualizzato(), creato.email(),
                    StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE.name(), esito == Esito.INVIATO, esito == Esito.NON_RIUSCITO,
                    MessaggiInvito.allaCreazione(esito, "Operatore creato"));
        }
    }

    private final CreazioneOperatori creazione;
    private final ConsegnaLinkAttivazione consegna;

    public OperatoriController(CreazioneOperatori creazione, ConsegnaLinkAttivazione consegna) {
        this.creazione = creazione;
        this.consegna = consegna;
    }

    /**
     * Crea l'Operatore, spedisce il link di attivazione e risponde {@code 201}. Se l'email non parte l'account
     * esiste comunque e la risposta lo dice, perché il Banco può reinviare il link. Non indica un indirizzo
     * della risorsa, perché in questa fase non esiste ancora una pagina che mostri il singolo Operatore.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OperatoreCreatoJson> crea(IdentitaAutenticata attore,
            @RequestBody NuovoOperatoreJson corpo) {
        OperatoreCreato creato = creazione.crea(attore, corpo.comando());
        Esito esito = consegna.consegna(creato.invito());
        return ResponseEntity.status(HttpStatus.CREATED).body(OperatoreCreatoJson.da(creato, esito));
    }
}
