package it.unina.picus.shared.servizi;

import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.interno.TokenInterniEd25519;

/** Chiave pubblica di PICUS per chi verifica i suoi token interni, senza token: non contiene segreti. */
@RestController
class JwksController {

    private final TokenInterniEd25519 token;

    JwksController(TokenInterniEd25519 token) {
        this.token = token;
    }

    @GetMapping(value = "/interno/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(token.jwks());
    }
}
