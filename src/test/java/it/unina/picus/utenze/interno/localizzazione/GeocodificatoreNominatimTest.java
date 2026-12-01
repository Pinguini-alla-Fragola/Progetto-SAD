package it.unina.picus.utenze.interno.localizzazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.LocalizzazioneNonDisponibileException;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.Coordinate;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("Lettura delle risposte di Nominatim")
class GeocodificatoreNominatimTest {

    private final GeocodificatoreNominatim geocodificatore = new GeocodificatoreNominatim(
            HttpClient.newHttpClient(), JsonMapper.builder().build(), URI.create("http://localhost:1/search"), "prova");

    @Test
    @DisplayName("Il primo risultato in Campania diventa il punto della sede")
    void primoRisultato() {
        assertThat(geocodificatore.primoRisultato("""
                [{"lat":"40.8412980","lon":"14.2487780","display_name":"156, Via Toledo, Napoli"}]
                """)).contains(new Coordinate(40.841298, 14.248778));
    }

    @Test
    @DisplayName("Nessun risultato, o un omonimo fuori dalla Campania, significa indirizzo non trovato")
    void nessunRisultato() {
        assertThat(geocodificatore.primoRisultato("[]")).isEmpty();
        assertThat(geocodificatore.primoRisultato("[{\"lat\":\"45.46\",\"lon\":\"9.19\"}]")).isEmpty();
    }

    @Test
    @DisplayName("Una risposta illeggibile vale come servizio non disponibile")
    void rispostaIlleggibile() {
        assertThatThrownBy(() -> geocodificatore.primoRisultato("<html>")).isInstanceOf(LocalizzazioneNonDisponibileException.class);
        assertThatThrownBy(() -> geocodificatore.primoRisultato("[{\"lat\":\"nord\",\"lon\":\"14\"}]"))
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
    }

    @Test
    @DisplayName("Un servizio irraggiungibile produce l'errore di localizzazione, non un errore generico")
    void servizioIrraggiungibile() {
        assertThatThrownBy(() -> geocodificatore.cerca("Via Toledo 156", "Napoli", "Napoli"))
                .isInstanceOf(LocalizzazioneNonDisponibileException.class);
    }
}
