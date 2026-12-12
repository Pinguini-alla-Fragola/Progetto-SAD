package it.unina.picus.rendicontazione.comune;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Messaggio per un valore del tipo sbagliato in un componente di un record {@link JsonRigoroso}. Per una lista di
 * valori semplici vale anche per un elemento sbagliato, e l'errore resta sul nome della lista.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface FormatoJson {

    /**
     * Messaggio per l'utente, senza il valore ricevuto.
     *
     * @return messaggio del campo
     */
    String value();

    /**
     * Nome del campo nel modulo, se diverso dal nome JSON: l'errore arriva così sul campo che la pagina mostra.
     *
     * @return campo dell'errore; vuoto per usare il nome del componente
     */
    String campo() default "";
}
