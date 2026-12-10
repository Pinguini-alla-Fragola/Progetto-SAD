package it.unina.picus.utenze.web;

import java.time.Duration;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;

import it.unina.picus.utenze.interno.applicazione.AppAndroid;

/**
 * Digital Asset Links: dichiara che l'app Android di PICUS appartiene a questo sito, così Android le permette di usare
 * le passkey di PICUS e di aprire i suoi collegamenti. Android legge il file senza sessione e senza redirect.
 */
@RestController
class AssociazioneAppController {

    private static final List<String> RELAZIONI = List.of(
            "delegate_permission/common.handle_all_urls",
            "delegate_permission/common.get_login_creds");

    private final AppAndroid appAndroid;

    AssociazioneAppController(AppAndroid appAndroid) {
        this.appAndroid = appAndroid;
    }

    @GetMapping(path = "/.well-known/assetlinks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<List<Dichiarazione>> assetLinks() {
        List<Dichiarazione> dichiarazioni = appAndroid.collegata()
                ? List.of(new Dichiarazione(RELAZIONI,
                        new Destinazione("android_app", appAndroid.pacchetto(), appAndroid.impronte())))
                : List.of();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(dichiarazioni);
    }

    record Dichiarazione(List<String> relation, Destinazione target) {
    }

    record Destinazione(String namespace,
            @JsonProperty("package_name") String pacchetto,
            @JsonProperty("sha256_cert_fingerprints") List<String> impronte) {
    }
}
