package it.unina.picus.shared;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;

/**
 * Attiva un bean solo quando le email partono davvero via SMTP: con {@code spring.mail.host} configurato e fuori dai
 * profili {@code dev} e {@code test}. Tutti gli adattatori SMTP di PICUS usano la stessa regola; senza SMTP ogni
 * modulo usa il proprio adattatore simulato.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Profile("!dev & !test")
@ConditionalOnExpression("!'${spring.mail.host:}'.trim().isEmpty()")
public @interface SmtpConfigurato {
}
