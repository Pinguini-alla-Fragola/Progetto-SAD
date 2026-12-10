package it.unina.picus.utenze.web;

import java.net.URI;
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
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.applicazione.CreazioneConInvito;
import it.unina.picus.utenze.interno.applicazione.CreazioneConInvito.OptCreata;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.ReinvioInvitoBanco;

@RestController
@RequestMapping("/api/opt")
class RegistrazioneOptController {

    private final CreazioneConInvito creazione;
    private final ReinvioInvitoBanco reinvio;
    private final AmministrazioneUtenze utenze;

    RegistrazioneOptController(CreazioneConInvito creazione, ReinvioInvitoBanco reinvio,
            AmministrazioneUtenze utenze) {
        this.creazione = creazione;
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
     * @param email email dell'organizzazione
     */
    @JsonRigoroso(campo = "opt", messaggio = "Sono ammessi solo i campi del modulo")
    record RichiestaCreazioneOpt(
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String codiceStruttura,
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String nome,
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String comune,
            @FormatoJson(value = RichiestaCreazioneOpt.TESTO, campo = "comune") String comuneCodice,
            @FormatoJson(RichiestaCreazioneOpt.TESTO) String email) {

        static final String TESTO = "Formato del campo non valido: è richiesto un valore testuale.";

        ComandoRegistrazioneOpt comando() {
            String comuneScelto = comune != null && !comune.isBlank() ? comune : comuneCodice;
            return new ComandoRegistrazioneOpt(codiceStruttura, nome, comuneScelto, email);
        }
    }

    /**
     * Risposta alla registrazione della OPT.
     *
     * @param accountId account creato
     * @param invitoInviato la posta ha accettato il link di attivazione
     * @param erroreInvio il link non è partito: il Banco può reinviarlo
     * @param messaggio testo per il Banco
     */
    record OptCreataJson(UUID accountId, boolean invitoInviato, boolean erroreInvio, String messaggio) {

        static OptCreataJson da(OptCreata creata) {
            Esito esito = creata.esito();
            return new OptCreataJson(creata.accountId(), esito == Esito.INVIATO, esito == Esito.NON_RIUSCITO,
                    MessaggiInvito.allaCreazione(esito, "Organizzazione partner registrata"));
        }
    }

    @PostMapping
    ResponseEntity<OptCreataJson> creaOpt(IdentitaAutenticata attore, @RequestBody RichiestaCreazioneOpt body) {
        OptCreata creata = creazione.creaOpt(attore, body.comando());
        return ResponseEntity.created(URI.create("/api/opt/" + creata.accountId())).body(OptCreataJson.da(creata));
    }

    @PostMapping("/{id}/reinvia-invito")
    ResponseEntity<EsitoReinvioJson> reinviaInvito(IdentitaAutenticata attore, @PathVariable UUID id) {
        return EsitoReinvioJson.risposta(id, reinvio.reinvia(attore, id, RuoloUtente.OPT));
    }

    @PostMapping("/{id}/revoca")
    AccountRevocatoJson revocaOpt(IdentitaAutenticata attore, @PathVariable UUID id) {
        utenze.revocaUtenzaOpt(attore, id);
        return AccountRevocatoJson.di(id, "Accesso dell'organizzazione partner revocato.");
    }
}
