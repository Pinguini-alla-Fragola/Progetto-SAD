package it.unina.picus.rendicontazioneremota.interno.integrazioni;

import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre;
import it.unina.picus.rendicontazioneremota.interno.applicazione.AvanzamentoConsumo;
import it.unina.picus.rendicontazioneremota.interno.applicazione.CodaEventi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventiRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.CambioTrimestre;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.FigureCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.Ignorato;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.RegoleCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.SchedaCambiata;
import it.unina.picus.rendicontazioneremota.interno.applicazione.ImpostazioniRendicontazione;
import it.unina.picus.utenze.api.RuoloUtente;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Legge le buste della coda {@code picus.rendicontazione}:
 * {@code {"id":…,"tipo":…,"versioneSchema":1,"occorsoIl":…,"dati":{…}}}. Una busta illeggibile non migliorerà
 * riprovando: va subito tra gli scartati. Un errore nell'elaborazione invece si riprova, con la politica dei tentativi
 * della fabbrica degli ascoltatori. Ogni elaborazione passa per l'{@linkplain AvanzamentoConsumo avanzamento del
 * consumatore}, con l'istante di produzione del messaggio (proprietà {@code timestamp} messa dal servizio), da cui la
 * sonda ricava l'età del messaggio più vecchio.
 */
@Component
@ConditionalOnProperty(name = ImpostazioniRendicontazione.PROPRIETA_INOLTRO_REMOTO, havingValue = "true")
class AscoltoEventiRendicontazione {

    private final EventiRendicontazione eventi;
    private final AvanzamentoConsumo avanzamento;
    private final JsonMapper json;
    private final Clock clock;

    AscoltoEventiRendicontazione(EventiRendicontazione eventi, AvanzamentoConsumo avanzamento, JsonMapper json,
            Clock clock) {
        this.eventi = eventi;
        this.avanzamento = avanzamento;
        this.json = json;
        this.clock = clock;
    }

    @RabbitListener(queues = CodaEventi.CODA)
    void ricevi(Message messaggio) {
        Instant prodottoIl = Optional.ofNullable(messaggio.getMessageProperties().getTimestamp())
                .map(Date::toInstant)
                .orElseGet(clock::instant);
        avanzamento.elabora(prodottoIl, () -> elabora(messaggio));
    }

    private void elabora(Message messaggio) {
        JsonNode busta;
        try {
            busta = json.readTree(messaggio.getBody());
        } catch (JacksonException e) {
            throw new AmqpRejectAndDontRequeueException("Busta della rendicontazione non leggibile", e);
        }
        eventi.elabora(uuid(busta, "id"), evento(busta));
    }

    static EventoRendicontazione evento(JsonNode busta) {
        String tipo = testo(busta, "tipo");
        JsonNode dati = busta.path("dati");
        return switch (tipo) {
            case "SchedaInviata", "SchedaRettificata" -> new SchedaCambiata(uuid(dati, "schedaId"),
                    uuid(dati, "autoreId"));
            case "RegoleRettificaCambiate" -> new RegoleCambiate(compilatori(testo(dati, "tipo")));
            case "FigureProfessionaliCambiate" -> new FigureCambiate();
            case "TrimestreCompletato" -> trimestre(PassaggioTrimestre.COMPLETATO, dati);
            case "TrimestreRiaperto" -> trimestre(PassaggioTrimestre.RIAPERTO, dati);
            default -> new Ignorato(tipo);
        };
    }

    private static CambioTrimestre trimestre(PassaggioTrimestre passaggio, JsonNode dati) {
        return new CambioTrimestre(passaggio, intero(dati, "anno"), intero(dati, "trimestre"),
                intero(dati, "progressivo"));
    }

    private static RuoloUtente compilatori(String tipoScheda) {
        return switch (tipoScheda.toUpperCase(Locale.ROOT)) {
            case "OPT" -> RuoloUtente.OPT;
            case "OPERATORE" -> RuoloUtente.OPERATORE;
            default -> throw rifiuto("tipo di scheda " + tipoScheda);
        };
    }

    private static String testo(JsonNode nodo, String campo) {
        JsonNode valore = nodo.get(campo);
        if (valore == null || !valore.isString() || valore.asString().isBlank()) {
            throw rifiuto("campo " + campo);
        }
        return valore.asString();
    }

    private static UUID uuid(JsonNode nodo, String campo) {
        try {
            return UUID.fromString(testo(nodo, campo));
        } catch (IllegalArgumentException e) {
            throw rifiuto("campo " + campo);
        }
    }

    private static int intero(JsonNode nodo, String campo) {
        JsonNode valore = nodo.get(campo);
        if (valore == null || !valore.isInt()) {
            throw rifiuto("campo " + campo);
        }
        return valore.intValue();
    }

    private static AmqpRejectAndDontRequeueException rifiuto(String cosa) {
        return new AmqpRejectAndDontRequeueException("Busta della rendicontazione senza " + cosa + " valido");
    }
}
