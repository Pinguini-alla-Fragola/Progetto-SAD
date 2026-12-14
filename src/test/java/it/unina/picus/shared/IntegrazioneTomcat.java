package it.unina.picus.shared;

import org.junit.jupiter.api.Tag;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Contesto completo su Tomcat reale, in ascolto su una porta libera, con PostgreSQL 17 in Docker.
 *
 * <p>Serve alle prove che MockMvc non può fare: intestazioni e corpi scritti davvero sulla connessione, pagine di
 * errore del contenitore, flussi SSE, reverse proxy. Tutte le classi hanno le stesse proprietà, così le classi senza
 * esigenze proprie condividono un solo contesto e un solo Tomcat:</p>
 * <ul>
 *   <li>il cookie di sessione non è {@code Secure}, perché i client di prova parlano HTTP in chiaro;</li>
 *   <li>il battito dei flussi SSE parte ogni secondo invece che ogni 25, così le prove del flusso non aspettano;</li>
 *   <li>il link «Stato dei servizi» ha la configurazione predefinita ({@code /stato/} di questo host), anche se
 *       l'ambiente imposta {@code PICUS_STATO_URL}.</li>
 * </ul>
 * <p>Una classe che aggiunge proprietà o bean sostituiti avvia un contesto suo: farlo solo quando la prova lo
 * richiede davvero.</p>
 */
@Tag("integrazione")
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.session.cookie.secure=false",
        "picus.aggiornamenti.battito=PT1S",
        "picus.stato-servizi.url="
})
@Import(PostgresqlDiProva.class)
public @interface IntegrazioneTomcat {
}
