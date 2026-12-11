package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.unit.DataSize;

/**
 * Il limite di un allegato è scritto in due punti: nella regola del dominio, che produce il messaggio per l'utente, e
 * nella configurazione multipart, che ferma il file prima che arrivi al controller. I due valori devono coincidere.
 */
@Tag("unit")
@DisplayName("Allegati: il limite della regola coincide con quello della configurazione multipart")
class LimiteAllegatiConfigurazioneTest {

    @Test
    @DisplayName("spring.servlet.multipart.max-file-size vale DIMENSIONE_MASSIMA_BYTE")
    void limiteAllineato() {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));

        String configurato = yaml.getObject().getProperty("spring.servlet.multipart.max-file-size");

        assertThat(configurato).as("max-file-size in application.yml").isNotNull();
        assertThat(DataSize.parse(configurato).toBytes()).isEqualTo(RegolaAllegati.DIMENSIONE_MASSIMA_BYTE);
    }

    @Test
    @DisplayName("max-request-size fa entrare tutti gli allegati ammessi più i campi, max-part-count una parte in più")
    void richiestaEParti() {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        var proprieta = yaml.getObject();

        long richiesta = DataSize.parse(proprieta.getProperty("spring.servlet.multipart.max-request-size")).toBytes();
        long allegati = (long) RegolaAllegati.MASSIMO_ALLEGATI * RegolaAllegati.DIMENSIONE_MASSIMA_BYTE;
        assertThat(richiesta).isGreaterThan(allegati).isLessThanOrEqualTo(allegati + DataSize.ofMegabytes(1).toBytes());

        // una parte per i campi, una per allegato e una in più: il file di troppo riceve il messaggio sul numero
        int parti = Integer.parseInt(proprieta.getProperty("server.tomcat.max-part-count"));
        assertThat(parti).isGreaterThan(RegolaAllegati.MASSIMO_ALLEGATI + 1);
    }
}
