package it.unina.picus.utenze.web;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.EsitoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.ReinvioInvitoBanco;

@RestController
@RequestMapping("/api/opt")
class RegistrazioneOptController {

    private final RegistrazioneOptService registrazioneService;
    private final ConsegnaLinkAttivazione consegna;
    private final ReinvioInvitoBanco reinvio;
    private final AmministrazioneUtenze utenze;

    RegistrazioneOptController(
            RegistrazioneOptService registrazioneService,
            ConsegnaLinkAttivazione consegna,
            ReinvioInvitoBanco reinvio,
            AmministrazioneUtenze utenze) {
        this.registrazioneService = registrazioneService;
        this.consegna = consegna;
        this.reinvio = reinvio;
        this.utenze = utenze;
    }

    /**
     * Campi del modulo di registrazione della OPT, tutti testi: il tipo lo controlla il lettore rigoroso condiviso.
     * Il comune può arrivare come {@code comune} o come {@code comuneCodice}, con la precedenza al primo; l'errore va
     * comunque sul campo {@code comune} della pagina.
     *
     * @param codiceStruttura codice della struttura
     * @param nome denominazione
     * @param comune codice del comune scelto
     * @param comuneCodice codice del comune, nome alternativo
     * @param codiceFiscale codice fiscale
     * @param email email dell'organizzazione
     */
    @JsonRigoroso(campo = "opt", messaggio = "Sono ammessi solo i campi del modulo")
    record RichiestaCreazioneOpt(
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String codiceStruttura,
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String nome,
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String comune,
            @FormatoJson(value = RichiestaCreazioneOpt.TESTO, campo = "comune") String comuneCodice,
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String codiceFiscale,
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String email) {

        static final String TESTO = "Formato del campo non valido: è richiesto un valore testuale.";

        ComandoRegistrazioneOpt comando() {
            String comuneScelto = comune != null && !comune.isBlank() ? comune : comuneCodice;
            return new ComandoRegistrazioneOpt(codiceStruttura, nome, comuneScelto, codiceFiscale, email);
        }
    }

    @PostMapping
    ResponseEntity<?> creaOpt(IdentitaAutenticata attore, @RequestBody RichiestaCreazioneOpt body) {
        EsitoRegistrazioneOpt esitoReg = registrazioneService.registraOpt(attore, body.comando());

        Esito esito = consegna.consegna(esitoReg.datiInvio());

        return ResponseEntity.created(URI.create("/api/opt/" + esitoReg.accountId()))
                .body(Map.of(
                        "accountId", esitoReg.accountId(),
                        "invitoInviato", esito == Esito.INVIATO,
                        "erroreInvio", esito == Esito.NON_RIUSCITO,
                        "messaggio", MessaggiInvito.allaCreazione(esito, "Organizzazione partner registrata")
                ));
    }

    @PostMapping("/{id}/reinvia-invito")
    ResponseEntity<?> reinviaInvito(IdentitaAutenticata attore, @PathVariable UUID id) {
        return EsitoReinvioJson.risposta(id, reinvio.reinvia(attore, id, RuoloUtente.OPT));
    }

    @PostMapping("/{id}/revoca")
    ResponseEntity<?> revocaOpt(IdentitaAutenticata attore, @PathVariable UUID id) {
        utenze.revocaUtenzaOpt(attore, id);
        return ResponseEntity.ok(Map.of(
                "accountId", id,
                "stato", UtenzeApi.StatoUtenza.REVOCATO.name(),
                "messaggio", "Accesso dell'organizzazione partner revocato."
        ));
    }
}
