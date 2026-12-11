package it.unina.picus.rendicontazione.compilatori;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import it.unina.picus.rendicontazione.applicazione.VerificaCompletezza;
import it.unina.picus.rendicontazione.compilatori.FotografiaAccount.RuoloCompilatore;
import it.unina.picus.rendicontazione.compilatori.FotografiaAccount.StatoAccount;
import it.unina.picus.rendicontazione.infrastruttura.Deduplica;
import it.unina.picus.rendicontazione.infrastruttura.TopologiaAmqp;

/**
 * Riceve gli eventi di Utenze dalla coda {@code rendicontazione.utenze}. Ogni busta si applica una volta sola, nella
 * transazione che aggiorna la replica; un {@code AccountAggiornato} di un operatore fa rivalutare la completezza dei
 * trimestri compilabili dopo il commit. Una busta illeggibile finisce, dopo i tentativi del broker, nella coda dei
 * messaggi scartati.
 */
@Component
class ConsumatoreEventiUtenze {

    /** Unico tipo di evento di Utenze che il servizio usa. */
    static final String ACCOUNT_AGGIORNATO = "AccountAggiornato";

    private static final Logger LOG = LoggerFactory.getLogger(ConsumatoreEventiUtenze.class);

    private final JsonMapper json;
    private final Deduplica deduplica;
    private final ReplicaCompilatori replica;
    private final VerificaCompletezza completezza;

    ConsumatoreEventiUtenze(JsonMapper json, Deduplica deduplica, ReplicaCompilatori replica,
            VerificaCompletezza completezza) {
        this.json = json;
        this.deduplica = deduplica;
        this.replica = replica;
        this.completezza = completezza;
    }

    /** Proprietà che spegne l'ascolto della coda, per le prove dell'infrastruttura che usano la coda da sole. */
    static final String ASCOLTO = "rendicontazione.utenze.ascolto";

    @RabbitListener(queues = TopologiaAmqp.CODA_UTENZE, autoStartup = "${" + ASCOLTO + ":true}")
    @Transactional
    public void ricevi(Message messaggio) {
        JsonNode busta = json.readTree(messaggio.getBody());
        UUID id = UUID.fromString(busta.required("id").asString());
        if (!deduplica.primaVolta(id)) {
            return;
        }
        String tipo = busta.required("tipo").asString();
        if (!ACCOUNT_AGGIORNATO.equals(tipo)) {
            LOG.debug("Evento di Utenze {} ignorato", tipo);
            return;
        }
        FotografiaAccount account = fotografia(busta.required("dati"));
        if (replica.applica(account) && account.ruolo() == RuoloCompilatore.OPERATORE) {
            completezza.dopoIlCommit(completezza.compilabili());
        }
    }

    private static FotografiaAccount fotografia(JsonNode dati) {
        JsonNode riferimento = dati.get("riferimento");
        return new FotografiaAccount(UUID.fromString(dati.required("accountId").asString()),
                RuoloCompilatore.valueOf(dati.required("ruolo").asString()),
                StatoAccount.valueOf(dati.required("stato").asString()), dati.required("nome").asString(),
                riferimento == null || riferimento.isNull() ? null : riferimento.asString(),
                dati.required("sequenza").asLong());
    }
}
