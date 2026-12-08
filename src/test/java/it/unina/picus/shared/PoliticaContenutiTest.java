package it.unina.picus.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Content Security Policy con gli indirizzi esterni letti dalle pagine ({@link ConnessioniEsterne}): solo l'origine
 * http o https di ciascuno entra in {@code connect-src}, il resto della politica resta quello di sempre.
 */
@Tag("unit")
@DisplayName("CSP: connect-src per gli indirizzi esterni")
class PoliticaContenutiTest {
    private static final String BASE = SecurityConfig.politicaContenuti(List.of());

    @Test
    @DisplayName("Senza indirizzi esterni le connessioni restano sullo stesso host")
    void senzaIndirizzi() {
        assertThat(BASE).contains("default-src 'self'", "frame-ancestors 'none'").doesNotContain("connect-src");
    }

    @Test
    @DisplayName("Con un indirizzo esterno connect-src aggiunge solo la sua origine, senza percorso né query")
    void origineDellIndirizzo() {
        assertThat(SecurityConfig.politicaContenuti(List.of(URI.create("https://status.example.org/stato/?a=1"))))
            .isEqualTo(BASE + "; connect-src 'self' https://status.example.org");
    }

    @Test
    @DisplayName("Schema e host in minuscolo, porta mantenuta, origini ripetute una volta sola")
    void origineNormalizzata() {
        assertThat(SecurityConfig.politicaContenuti(List.of(
                URI.create("HTTPS://Stato.Example.org:8443/stato/"),
                URI.create("https://stato.example.org:8443/altro"),
                URI.create("http://127.0.0.1:8090/stato/"))))
            .isEqualTo(BASE + "; connect-src 'self' https://stato.example.org:8443 http://127.0.0.1:8090");
    }

    @Test
    @DisplayName("Indirizzi relativi o con altri schemi non aprono connessioni")
    void indirizziIgnorati() {
        assertThat(SecurityConfig.politicaContenuti(List.of(URI.create("/stato/"), URI.create("javascript:alert(1)"),
                URI.create("ftp://stato.example.org/"), URI.create("data:text/plain,x"))))
            .isEqualTo(BASE);
    }
}
