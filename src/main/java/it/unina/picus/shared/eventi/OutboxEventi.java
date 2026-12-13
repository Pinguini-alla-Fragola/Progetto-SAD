package it.unina.picus.shared.eventi;

import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongFunction;
import java.util.regex.Pattern;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import tools.jackson.databind.json.JsonMapper;

/**
 * Scrive gli eventi nell'outbox, nella transazione di chi cambia i dati: l'evento esiste solo se la transazione è
 * confermata. Il relay li pubblica dopo il commit; senza broker restano nella tabella.
 *
 * <p>Non usa {@code @Transactional}: si può chiamare anche durante il completamento della transazione (per esempio
 * appena prima del commit), purché una transazione sia attiva, altrimenti rifiuta la scrittura come
 * {@code Propagation.MANDATORY}.</p>
 */
@Component
public class OutboxEventi {

    /** Formato W3C di {@code traceparent}: versione, trace id, parent id, flag. */
    private static final Pattern TRACEPARENT = Pattern.compile("[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
    private static final int LUNGHEZZA_CHIAVE = 64;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock orologio;
    private final ObjectProvider<SvegliaRelay> sveglie;

    OutboxEventi(JdbcClient jdbc, JsonMapper json, Clock orologio, ObjectProvider<SvegliaRelay> sveglie) {
        this.jdbc = jdbc;
        this.json = json;
        this.orologio = orologio;
        this.sveglie = sveglie;
    }

    /**
     * Scrive un evento nella transazione corrente.
     *
     * @param tipo tipo dell'evento
     * @param chiave oggetto a cui si riferisce (per esempio l'identificativo dell'account), al massimo 64 caratteri
     * @param dati dati dell'evento, serializzati in JSON
     * @return identificativo e sequenza dell'evento
     * @throws IllegalTransactionStateException se non c'è una transazione attiva
     */
    public EventoScritto scrivi(TipoEvento tipo, String chiave, Object dati) {
        return scrivi(tipo, chiave, sequenza -> dati);
    }

    /**
     * Scrive un evento i cui dati contengono la sua stessa sequenza, come una fotografia che il consumatore confronta
     * con l'ultima applicata.
     *
     * @param tipo tipo dell'evento
     * @param chiave oggetto a cui si riferisce, al massimo 64 caratteri
     * @param dati dati dell'evento, costruiti a partire dalla sequenza assegnata
     * @return identificativo e sequenza dell'evento
     * @throws IllegalTransactionStateException se non c'è una transazione attiva
     */
    public EventoScritto scrivi(TipoEvento tipo, String chiave, LongFunction<?> dati) {
        Objects.requireNonNull(tipo, "tipo");
        if (chiave == null || chiave.isBlank() || chiave.length() > LUNGHEZZA_CHIAVE) {
            throw new IllegalArgumentException("Chiave dell'evento non valida: " + chiave);
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalTransactionStateException("Un evento si scrive solo dentro una transazione attiva");
        }
        long sequenza = jdbc.sql("select nextval(pg_get_serial_sequence('outbox_eventi', 'sequenza'))")
                .query(Long.class).single();
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into outbox_eventi (id, tipo, chiave, sequenza, dati, traceparent, creato_il)
                values (:id, :tipo, :chiave, :sequenza, cast(:dati as jsonb), :traceparent, :creatoIl)
                """)
                .param("id", id)
                .param("tipo", tipo.chiaveDiInstradamento())
                .param("chiave", chiave)
                .param("sequenza", sequenza)
                .param("dati", json.writeValueAsString(Objects.requireNonNull(dati.apply(sequenza), "dati")))
                .param("traceparent", traceparentCorrente())
                .param("creatoIl", Instant.now(orologio).atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
        svegliaDopoIlCommit();
        return new EventoScritto(id, sequenza);
    }

    /**
     * Ultima sequenza confermata e visibile alla transazione corrente; zero se l'outbox non ha mai avuto eventi.
     *
     * @return sequenza più alta letta nell'outbox
     */
    public long ultimaSequenza() {
        return jdbc.sql("select coalesce(max(sequenza), 0) from outbox_eventi").query(Long.class).single();
    }

    /**
     * Ultima sequenza confermata per ognuna delle chiavi indicate, visibile alla transazione corrente.
     *
     * @param tipo tipo degli eventi
     * @param chiavi chiavi da leggere
     * @return coppie chiave e sequenza, senza le chiavi che non hanno eventi
     */
    public List<SequenzaPerChiave> ultimeSequenze(TipoEvento tipo, List<String> chiavi) {
        if (chiavi.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                select chiave, max(sequenza) as sequenza from outbox_eventi
                 where tipo = :tipo and chiave in (:chiavi)
                 group by chiave
                """)
                .param("tipo", tipo.chiaveDiInstradamento())
                .param("chiavi", chiavi)
                .query((riga, numero) -> new SequenzaPerChiave(riga.getString("chiave"), riga.getLong("sequenza")))
                .list();
    }

    /**
     * Ultima sequenza di una chiave.
     *
     * @param chiave chiave dell'oggetto
     * @param sequenza sequenza più alta dei suoi eventi
     */
    public record SequenzaPerChiave(String chiave, long sequenza) {
    }

    /** Il relay, se c'è, parte appena la transazione è confermata invece di aspettare il controllo periodico. */
    private void svegliaDopoIlCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sveglie.ifAvailable(SvegliaRelay::sveglia);
            }
        });
    }

    /** Il contesto di traccia della richiesta in corso, se ne ha uno valido. */
    private static String traceparentCorrente() {
        RequestAttributes attributi = RequestContextHolder.getRequestAttributes();
        if (attributi instanceof ServletRequestAttributes servlet) {
            String valore = servlet.getRequest().getHeader("traceparent");
            if (valore != null && TRACEPARENT.matcher(valore).matches()) {
                return valore;
            }
        }
        return null;
    }
}
