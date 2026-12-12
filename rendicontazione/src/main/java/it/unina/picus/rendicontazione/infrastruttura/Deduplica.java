package it.unina.picus.rendicontazione.infrastruttura;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Riconosce i messaggi già elaborati. Il broker consegna almeno una volta: il consumatore chiama
 * {@link #primaVolta(UUID)} nella stessa transazione in cui applica il messaggio, così una consegna ripetuta, o
 * arrivata mentre la prima è ancora in corso, non ha effetti.
 */
@Component
public class Deduplica {

    private final JdbcClient jdbc;
    private final Clock orologio;
    private final ProprietaRendicontazione proprieta;

    /**
     * @param jdbc accesso al database del servizio
     * @param orologio orologio, se l'applicazione ne definisce uno
     * @param proprieta configurazione del servizio
     */
    public Deduplica(JdbcClient jdbc, ObjectProvider<Clock> orologio, ProprietaRendicontazione proprieta) {
        this.jdbc = jdbc;
        this.orologio = orologio.getIfAvailable(Clock::systemUTC);
        this.proprieta = proprieta;
    }

    /**
     * Registra il messaggio come ricevuto. Va chiamato dentro una transazione già aperta: se la transazione
     * fallisce, il messaggio torna «mai visto» e la riconsegna lo elabora.
     *
     * @param idMessaggio id della busta dell'evento
     * @return {@code true} la prima volta, {@code false} per un messaggio già elaborato
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean primaVolta(UUID idMessaggio) {
        return jdbc.sql("""
                insert into messaggi_ricevuti (id, ricevuto_il) values (:id, :adesso)
                on conflict (id) do nothing""")
            .param("id", idMessaggio)
            .param("adesso", OffsetDateTime.ofInstant(orologio.instant(), ZoneOffset.UTC))
            .update() == 1;
    }

    /**
     * Ogni notte toglie gli identificativi più vecchi del periodo di conservazione: un messaggio così vecchio non
     * viene più riconsegnato.
     */
    @Scheduled(cron = "0 30 3 * * *", zone = "Europe/Rome")
    @Transactional
    public void pulisci() {
        jdbc.sql("delete from messaggi_ricevuti where ricevuto_il < :limite")
            .param("limite", OffsetDateTime.ofInstant(
                orologio.instant().minus(proprieta.relay().conservazione()), ZoneOffset.UTC))
            .update();
    }
}
