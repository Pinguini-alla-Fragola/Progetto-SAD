package it.unina.picus.rendicontazione.comune;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Segna un record come corpo JSON da leggere con {@link LettoreJsonRigoroso}: campi sconosciuti, numeri con
 * decimali, testi al posto di numeri o booleani e valori di tipo sbagliato diventano errori sul campo, mai
 * conversioni silenziose. Vale anche per i record annidati, per esempio gli elementi di una lista.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface JsonRigoroso {

    /**
     * Campo a cui attribuire un corpo che non è un oggetto o che contiene campi non previsti. Conta solo per il
     * record letto come corpo; per un record annidato l'errore va sul suo percorso, per esempio {@code voci[2]}.
     *
     * @return nome del campo dell'errore
     */
    String campo() default "corpo";

    /**
     * Messaggio per un oggetto non valido e per i suoi componenti senza {@link FormatoJson}.
     *
     * @return messaggio per l'utente, senza i valori ricevuti
     */
    String messaggio();
}
