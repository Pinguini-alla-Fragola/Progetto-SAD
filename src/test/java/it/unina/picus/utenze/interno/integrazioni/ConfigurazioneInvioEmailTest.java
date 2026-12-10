package it.unina.picus.utenze.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;

import it.unina.picus.shared.SpedizioneEmail;
import it.unina.picus.utenze.interno.applicazione.InvioEmail;
class ConfigurazioneInvioEmailTest {

    // Come nell'applicazione, le proprietà si convertono con i convertitori di Spring Boot (per esempio le durate).
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(ctx -> ctx.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(ConfigurazioneInvioEmail.class)
            .withPropertyValues("picus.utenze.attivazione.validita=PT72H")
            .withBean(SpedizioneEmail.class, () -> new SpedizioneEmail(mock(JavaMailSender.class),
                    "https://picus.test", "noreply@picus.test", "PICUS"));

    @Test
    void conHostSmtpEProfiloTest_selezionaSoloSimulato() {
        contextRunner
                .withPropertyValues("spring.mail.host=smtp.esempio.it")
                .withSystemProperties()
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("test"))
                .run(context -> {
                    assertThat(context).hasSingleBean(InvioEmail.class);
                    assertThat(context).hasSingleBean(InvioEmailSimulato.class);
                    assertThat(context).doesNotHaveBean(InvioEmailSmtp.class);
                });
    }

    @Test
    void conHostSmtpEProfiloDevelopment_selezionaSoloSmtp() {
        contextRunner
                .withPropertyValues("spring.mail.host=smtp.esempio.it")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("development"))
                .run(context -> {
                    assertThat(context).hasSingleBean(InvioEmail.class);
                    assertThat(context).hasSingleBean(InvioEmailSmtp.class);
                    assertThat(context).doesNotHaveBean(InvioEmailSimulato.class);
                });
    }

    @Test
    void conHostSmtpEProfiloDev_selezionaSoloSimulato() {
        contextRunner
                .withPropertyValues("spring.mail.host=smtp.esempio.it")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("dev"))
                .run(context -> {
                    assertThat(context).hasSingleBean(InvioEmail.class);
                    assertThat(context).hasSingleBean(InvioEmailSimulato.class);
                });
    }

    @Test
    void senzaHostSmtp_selezionaSoloSimulato() {
        contextRunner
                .run(context -> {
                    assertThat(context).hasSingleBean(InvioEmail.class);
                    assertThat(context).hasSingleBean(InvioEmailSimulato.class);
                });
    }
}