package it.unina.picus.utenze.web;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze;

@RestController
@RequestMapping("/api/operatori")
class RevocaOperatoriController {

    private final AmministrazioneUtenze utenze;

    RevocaOperatoriController(AmministrazioneUtenze utenze) {
        this.utenze = utenze;
    }

    @PostMapping("/{id}/revoca")
    ResponseEntity<?> revocaOperatore(IdentitaAutenticata attore, @PathVariable UUID id) {
        utenze.revocaUtenzaOperatore(attore, id);
        return ResponseEntity.ok(Map.of(
                "accountId", id,
                "stato", UtenzeApi.StatoUtenza.REVOCATO.name(),
                "messaggio", "Accesso dell'operatore revocato."
        ));
    }
}
