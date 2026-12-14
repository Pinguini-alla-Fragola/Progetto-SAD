package it.unina.picus.utenze.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.interno.applicazione.InvioEmail;

@Tag("unit")
@DisplayName("Scelta dell'adattatore di invio delle email")
class ConfigurazioneInvioEmailTest {

    // Come nell'applicazione, le proprietà si convertono con i convertitori di Spring Boot (per esempio le durate).
    // Il mittente è un JavaMailSenderImpl non configurato invece di un mock: nessun invio parte e il test non paga
    // l'avvio di Mockito.
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(ctx -> ctx.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(ConfigurazioneInvioEmail.class)
            .withPropertyValues("picus.utenze.attivazione.validita=PT72H")
            .withBean(SpedizioneEmail.class, () -> new SpedizioneEmail(new JavaMailSenderImpl(),
                    "https://picus.test", "noreply@picus.test", "PICUS"));

    // JUnit converte il nome completo in Class.
    @ParameterizedTest(name = "host SMTP e profilo {0}: solo {1}")
    @CsvSource({
        "test,        it.unina.picus.utenze.interno.integrazioni.InvioEmailSimulato,"
                + " it.unina.picus.utenze.interno.integrazioni.InvioEmailSmtp",
        "development, it.unina.picus.utenze.interno.integrazioni.InvioEmailSmtp,"
                + " it.unina.picus.utenze.interno.integrazioni.InvioEmailSimulato",
        "dev,         it.unina.picus.utenze.interno.integrazioni.InvioEmailSimulato,"
                + " it.unina.picus.utenze.interno.integrazioni.InvioEmailSmtp"
    })
    @DisplayName("Con l'host SMTP il profilo decide l'adattatore")
    void conHostSmtp_ilProfiloDecideLAdattatore(String profilo, Class<?> scelto, Class<?> escluso) {
        contextRunner
                .withPropertyValues("spring.mail.host=smtp.esempio.it")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles(profilo))
                .run(context -> {
                    assertThat(context).hasSingleBean(InvioEmail.class);
                    assertThat(context).hasSingleBean(scelto);
                    assertThat(context).doesNotHaveBean(escluso);
                });
    }

    @Test
    @DisplayName("Senza host SMTP si usa solo l'adattatore simulato che scrive nel log")
    void senzaHostSmtp_selezionaSoloSimulato() {
        contextRunner
                .run(context -> {
                    assertThat(context).hasSingleBean(InvioEmail.class);
                    assertThat(context).hasSingleBean(InvioEmailSimulato.class);
                    assertThat(context).doesNotHaveBean(InvioEmailSmtp.class);
                });
    }
}
