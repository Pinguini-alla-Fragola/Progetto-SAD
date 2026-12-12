package it.unina.picus.rendicontazione.comune;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Suite di integrazione del servizio: contesto Spring completo con MockMvc, PostgreSQL di prova e Utenze simulata.
 * Le richieste portano in {@code Authorization: Bearer} un token utente firmato come lo firma PICUS, verificato con
 * il JWKS di PICUS simulato; senza token il servizio risponde 401. Il profilo
 * {@code test} è quello delle prove dell'infrastruttura: relay fermo, niente esportazione OTLP.
 */
@Tag("integrazione")
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ServizioDiProva.class)
public @interface IntegrazioneServizio {
}
