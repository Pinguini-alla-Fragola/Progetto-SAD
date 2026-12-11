package it.unina.picus.comunicazioni.interno.integrazioni;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sceglie come inviare le notifiche ai dispositivi: Firebase Cloud Messaging se c'è la chiave dell'account di servizio
 * ({@code picus.comunicazioni.notifiche-dispositivi.credenziali}), altrimenti nessun invio. Una chiave che non si legge
 * non ferma PICUS: si annota l'errore e le notifiche restano nella campanella.
 */
@Configuration(proxyBeanMethods = false)
class ConfigurazioneNotificheDispositivi {

    private static final Logger LOG = LoggerFactory.getLogger(ConfigurazioneNotificheDispositivi.class);

    @Bean
    PostinoNotifiche postinoNotifiche(
            @Value("${picus.comunicazioni.notifiche-dispositivi.credenziali:}") String credenziali,
            @Value("${picus.comunicazioni.notifiche-dispositivi.timeout:PT10S}") Duration timeout, Clock clock) {
        if (credenziali == null || credenziali.isBlank()) {
            LOG.info("Notifiche sui dispositivi spente: nessuna chiave di Firebase configurata");
            return new PostinoSpento();
        }
        JsonMapper json = JsonMapper.builder().build();
        try {
            CredenzialiFirebase lette = CredenzialiFirebase.leggi(Path.of(credenziali.strip()), json);
            LOG.info("Notifiche sui dispositivi attive con Firebase (progetto {})", lette.progetto());
            HttpClient http = HttpClient.newBuilder().connectTimeout(timeout).build();
            return new PostinoFcm(lette, http, json, PostinoFcm.FCM, timeout, clock);
        } catch (IOException | IllegalArgumentException errore) {
            LOG.error("Notifiche sui dispositivi spente: chiave di Firebase non leggibile ({})", errore.getMessage());
            return new PostinoSpento();
        }
    }
}
