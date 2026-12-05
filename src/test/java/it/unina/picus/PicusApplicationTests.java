package it.unina.picus;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

import it.unina.picus.shared.IntegrazionePostgresql;

@IntegrazionePostgresql
class PicusApplicationTests {

    @Test
    void contextLoads(ApplicationContext contesto) {
        assertThat(contesto.getBean(PicusApplication.class)).isNotNull();
    }
}
