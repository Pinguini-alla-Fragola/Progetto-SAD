package it.unina.picus.utenze.web;

import java.net.URI;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;
import it.unina.picus.utenze.interno.applicazione.AttivazioneUtenzaService.DatiInvioAttivazione;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione;
import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;
import it.unina.picus.utenze.interno.applicazione.DatiOptNonValidiException;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.EsitoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.ReinvioInvitoBanco;

@RestController
@RequestMapping("/api/opt")
class RegistrazioneOptController {

    private static final String NON_DISPONIBILE = "Funzionalità non disponibile nel profilo skeleton";
    private final Optional<RegistrazioneOptService> registrazioneService;
    private final Optional<ConsegnaLinkAttivazione> consegna;
    private final Optional<ReinvioInvitoBanco> reinvio;
    private final AmministrazioneUtenze utenze;

    RegistrazioneOptController(
            Optional<RegistrazioneOptService> registrazioneService,
            Optional<ConsegnaLinkAttivazione> consegna,
            Optional<ReinvioInvitoBanco> reinvio,
            AmministrazioneUtenze utenze) {
        this.registrazioneService = registrazioneService;
        this.consegna = consegna;
        this.reinvio = reinvio;
        this.utenze = utenze;
    }

    record RichiestaCreazioneOpt(
            Object codiceStruttura,
            Object nome,
            Object comune,
            Object comuneCodice,
            Object codiceFiscale,
            Object email
    ) {
        String comuneRisolto() {
            String c = soloStringa(comune, "comune");
            return c != null && !c.isBlank() ? c : soloStringa(comuneCodice, "comune");
        }

        static String soloStringa(Object valore, String campo) {
            if (valore == null) {
                return null;
            }
            if (!(valore instanceof String s)) {
                throw new DatiOptNonValidiException(campo, "Formato del campo non valido: è richiesto un valore testuale.");
            }
            return s;
        }
    }

    @PostMapping
    ResponseEntity<?> creaOpt(IdentitaAutenticata attore, @RequestBody RichiestaCreazioneOpt body) {
        if (registrazioneService.isEmpty()) {
            return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, NON_DISPONIBILE);
        }

        EsitoRegistrazioneOpt esitoReg = registrazioneService.get().registraOpt(attore, new ComandoRegistrazioneOpt(
                RichiestaCreazioneOpt.soloStringa(body.codiceStruttura(), "codiceStruttura"),
                RichiestaCreazioneOpt.soloStringa(body.nome(), "nome"),
                body.comuneRisolto(),
                RichiestaCreazioneOpt.soloStringa(body.codiceFiscale(), "codiceFiscale"),
                RichiestaCreazioneOpt.soloStringa(body.email(), "email")
        ));

        Esito esito = consegnaLink(esitoReg.datiInvio());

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
        if (reinvio.isEmpty()) {
            return ErroreApi.risposta(HttpStatus.SERVICE_UNAVAILABLE, NON_DISPONIBILE);
        }
        return EsitoReinvioJson.risposta(id, reinvio.get().reinvia(attore, id, RuoloUtente.OPT));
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

    /** Spedisce il link; senza servizio di consegna (profilo skeleton) l'invito resta solo generato. */
    private Esito consegnaLink(DatiInvioAttivazione datiInvio) {
        return consegna.map(c -> c.consegna(datiInvio)).orElse(Esito.SIMULATO);
    }
}
