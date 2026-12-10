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
}
