package it.unina.picus.rendicontazione.infrastruttura;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.micrometer.tracing.Tracer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Eventi in uscita del servizio. Chi cambia i dati chiama {@link #scrivi(String, String, Object)} nella propria
 * transazione: l'evento esiste solo se il cambiamento è confermato, e {@link RelayOutbox} lo pubblica sul broker
 * anche se in quel momento il broker è fermo.
 */
@Component
public class Outbox {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock orologio;
    private final ObjectProvider<Tracer> tracciatore;

    /**
     * @param jdbc accesso al database del servizio
     * @param json serializzatore JSON dell'applicazione
     * @param orologio orologio, se l'applicazione ne definisce uno
     * @param tracciatore tracciatore, per legare l'evento alla traccia della richiesta
     */
    public Outbox(JdbcClient jdbc, JsonMapper json, ObjectProvider<Clock> orologio,
                  ObjectProvider<Tracer> tracciatore) {
        this.jdbc = jdbc;
        this.json = json;
        this.orologio = orologio.getIfAvailable(Clock::systemUTC);
        this.tracciatore = tracciatore;
    }

    /**
     * Registra un evento da pubblicare con chiave di instradamento {@code rendicontazione.<tipo>}. Va chiamato dentro
     * una transazione già aperta.
     *
     * @param tipo tipo dell'evento, per esempio {@code SchedaInviata}
     * @param chiave chiave dell'aggregato (per esempio l'id della scheda), utile a leggere il registro
     * @param dati contenuto del campo {@code dati} della busta, serializzato in JSON
     * @return identificativo dell'evento, che diventa l'id della busta e il {@code message_id} AMQP
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID scrivi(String tipo, String chiave, Object dati) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into outbox (id, tipo, chiave, dati, traceparent, creato_il)
                values (:id, :tipo, :chiave, cast(:dati as jsonb), :traceparent, :creatoIl)""")
            .param("id", id)
            .param("tipo", tipo)
            .param("chiave", chiave)
            .param("dati", json.writeValueAsString(dati))
            .param("traceparent", Osservabilita.traceparentCorrente(tracciatore.getIfAvailable()))
            .param("creatoIl", OffsetDateTime.ofInstant(orologio.instant(), ZoneOffset.UTC))
            .update();
        return id;
    }
}
