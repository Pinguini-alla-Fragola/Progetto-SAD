package it.unina.picus.rendicontazioneremota.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.CambioTrimestre;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.FigureCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.Ignorato;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.RegoleCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.SchedaCambiata;
import it.unina.picus.utenze.api.RuoloUtente;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Tag("unit")
@DisplayName("Buste della coda picus.rendicontazione")
class AscoltoEventiRendicontazioneTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SCHEDA = "11111111-1111-1111-1111-111111111111";
    private static final String AUTORE = "22222222-2222-2222-2222-222222222222";

    @Test
    @DisplayName("Scheda inviata e rettificata: scheda e autore")
    void schede() {
        assertThat(evento("SchedaInviata", """
                {"schedaId":"%s","autoreId":"%s","tipo":"OPERATORE","anno":2026,"trimestre":3}""".formatted(SCHEDA, AUTORE)))
                .isEqualTo(new SchedaCambiata(UUID.fromString(SCHEDA), UUID.fromString(AUTORE)));
        assertThat(evento("SchedaRettificata", """
                {"schedaId":"%s","autoreId":"%s","tipo":"OPT","anno":2026,"trimestre":3,"versione":2}"""
                .formatted(SCHEDA, AUTORE)))
                .isEqualTo(new SchedaCambiata(UUID.fromString(SCHEDA), UUID.fromString(AUTORE)));
    }

    @Test
    @DisplayName("Regole cambiate: il ruolo che compila quel tipo di scheda")
    void regole() {
        assertThat(evento("RegoleRettificaCambiate", "{\"tipo\":\"OPT\"}"))
                .isEqualTo(new RegoleCambiate(RuoloUtente.OPT));
        assertThat(evento("RegoleRettificaCambiate", "{\"tipo\":\"OPERATORE\"}"))
                .isEqualTo(new RegoleCambiate(RuoloUtente.OPERATORE));
    }

    @Test
    @DisplayName("Figure professionali cambiate: la revisione non serve, conta solo il tipo")
    void figure() {
        assertThat(evento("FigureProfessionaliCambiate", "{\"revisione\":4}")).isEqualTo(new FigureCambiate());
    }

    @Test
    @DisplayName("Trimestre completato e riaperto, con il progressivo del passaggio")
    void trimestri() {
        String dati = "{\"anno\":2026,\"trimestre\":3,\"attesi\":101,\"ricevuti\":100,\"progressivo\":2}";

        assertThat(evento("TrimestreRiaperto", dati))
                .isEqualTo(new CambioTrimestre(PassaggioTrimestre.RIAPERTO, 2026, 3, 2));
        assertThat(evento("TrimestreCompletato", dati))
                .isEqualTo(new CambioTrimestre(PassaggioTrimestre.COMPLETATO, 2026, 3, 2));
    }

    @Test
    @DisplayName("Un tipo sconosciuto si ignora; una busta senza i campi necessari va subito tra gli scartati")
    void busteNonValide() {
        assertThat(evento("AccountAggiornato", "{}")).isEqualTo(new Ignorato("AccountAggiornato"));
        assertThatThrownBy(() -> evento("SchedaInviata", "{\"schedaId\":\"non-uuid\"}"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> evento("TrimestreCompletato", "{\"anno\":2026,\"trimestre\":\"3\"}"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> evento("RegoleRettificaCambiate", "{\"tipo\":\"BANCO\"}"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> AscoltoEventiRendicontazione.evento(JSON.readTree("{\"dati\":{}}")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    private static Object evento(String tipo, String dati) {
        JsonNode busta = JSON.readTree("""
                {"id":"%s","tipo":"%s","versioneSchema":1,"occorsoIl":"2026-12-12T01:00:00Z","dati":%s}"""
                .formatted(UUID.randomUUID(), tipo, dati));
        return AscoltoEventiRendicontazione.evento(busta);
    }
}
