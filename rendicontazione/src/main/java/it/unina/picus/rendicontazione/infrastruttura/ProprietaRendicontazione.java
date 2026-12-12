package it.unina.picus.rendicontazione.infrastruttura;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Collegamenti del servizio con PICUS e con il broker.
 *
 * @param picusUrl indirizzo interno di PICUS ({@code RENDICONTAZIONE_PICUS_URL}): JWKS dei token utente e API
 *                 {@code /interno}
 * @param chiave chiave privata Ed25519 del servizio in PEM PKCS#8 ({@code RENDICONTAZIONE_CHIAVE}); vuota: chiave
 *               effimera, solo per sviluppo e prove
 * @param relay ritmo e attesa massima del relay dell'outbox
 */
@ConfigurationProperties("rendicontazione")
public record ProprietaRendicontazione(
    @DefaultValue("http://localhost:8080") URI picusUrl,
    @DefaultValue("") String chiave,
    @DefaultValue Relay relay) {

    /**
     * Relay dell'outbox.
     *
     * @param lotto eventi pubblicati al massimo per giro
     * @param attesaConferma attesa massima della conferma del broker per ogni evento
     * @param attesaMassima attesa massima tra due tentativi quando il broker non risponde
     * @param conservazione per quanto restano gli eventi inviati e gli identificativi dei messaggi ricevuti
     */
    public record Relay(
        @DefaultValue("50") int lotto,
        @DefaultValue("5s") Duration attesaConferma,
        @DefaultValue("60s") Duration attesaMassima,
        @DefaultValue("30d") Duration conservazione) {
    }
}
