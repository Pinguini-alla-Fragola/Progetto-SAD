package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.utenze.api.RuoloUtente;

/*
Avviso sul telefono di una notifica: stesso titolo e stessa pagina della campanella (centro-notifiche.js), nessun dato
oltre al tipo. Tecniche: classi di equivalenza sui tipi notificabili e no, sui riferimenti della notifica (contatto,
pratica, comunicazione, trimestre) e sui ruoli.
*/
@Tag("unit")
@DisplayName("Avviso sul dispositivo di una notifica")
class AvvisoDispositivoTest {

    private static final Instant ORA = Instant.parse("2026-12-11T17:00:00Z");
    private static final Duration VALIDITA = Duration.ofHours(1);
    private static final UUID RICHIESTA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID CONTATTO = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID COMUNICAZIONE = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    @ParameterizedTest(name = "{0} ha un titolo e il testo uguale per tutti")
    @EnumSource(value = TipoAvviso.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"RISPOSTA_TARDIVA", "SCHEDE_TRIMESTRE_RIAPERTO"})
    void ogniNotificaHaTitolo(TipoAvviso tipo) {
        AvvisoDispositivo avviso = AvvisoDispositivo.di(notifica(tipo, RICHIESTA, null, null, null, null),
                RuoloUtente.OPT, VALIDITA);

        assertThat(avviso.titolo()).isNotBlank().doesNotContain("Notifica");
        assertThat(avviso.testo()).isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
        assertThat(avviso.indirizzo()).startsWith("/").doesNotContain("//");
    }

    @Test
    @DisplayName("Il trimestre riaperto ha titolo e testo approvati dal committente e apre il monitoraggio del trimestre")
    void trimestreRiaperto() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.SCHEDE_TRIMESTRE_RIAPERTO, null, null, null, 2026, 3), RuoloUtente.BANCO,
                VALIDITA);

        assertThat(avviso.titolo()).isEqualTo("Nuove schede operatore da ricevere");
        assertThat(avviso.testo()).isEqualTo(
                "Per il trimestre indicato risultano nuove schede da ricevere. Consulta il riepilogo aggiornato.");
        assertThat(avviso.indirizzo()).isEqualTo("/banco/dashboard?anno=2026&trimestre=3#rendicontazione");
    }

    @Test
    @DisplayName("Un avviso che non è una notifica del centro notifiche non diventa un avviso sul telefono")
    void nonNotificabile() {
        var notifica = notifica(TipoAvviso.RISPOSTA_TARDIVA, RICHIESTA, CONTATTO, null, null, null);

        assertThatThrownBy(() -> AvvisoDispositivo.di(notifica, RuoloUtente.OPT, VALIDITA))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Il contatto di disponibilità apre la pagina del contatto, prima della pratica")
    void contatto() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.RICHIESTA_DISPONIBILITA, RICHIESTA, CONTATTO, null, null, null),
                RuoloUtente.OPERATORE, VALIDITA);

        assertThat(avviso.titolo()).isEqualTo("Nuova richiesta di disponibilità");
        assertThat(avviso.indirizzo()).isEqualTo("/richieste/contatti/" + CONTATTO);
    }

    @Test
    @DisplayName("La pratica riporta il Banco alla coda e gli altri alla loro vista, se ne hanno una")
    void pratica() {
        var proposta = notifica(TipoAvviso.PROPOSTA_APPUNTAMENTO, RICHIESTA, null, null, null, null);
        var accordo = notifica(TipoAvviso.ACCORDO_CONFERMATO, RICHIESTA, null, null, null, null);

        assertThat(AvvisoDispositivo.di(proposta, RuoloUtente.BANCO, VALIDITA).indirizzo())
                .isEqualTo("/richieste/" + RICHIESTA + "?da=coda");
        assertThat(AvvisoDispositivo.di(proposta, RuoloUtente.OPT, VALIDITA).indirizzo())
                .isEqualTo("/richieste/" + RICHIESTA + "?da=assegnazioni");
        assertThat(AvvisoDispositivo.di(accordo, RuoloUtente.OPERATORE, VALIDITA).indirizzo())
                .isEqualTo("/richieste/" + RICHIESTA);
        assertThat(AvvisoDispositivo.di(
                notifica(TipoAvviso.RICHIESTA_RIFIUTATA, RICHIESTA, null, null, null, null), RuoloUtente.OPT, VALIDITA)
                .indirizzo()).isEqualTo("/richieste/" + RICHIESTA + "?da=mie");
    }

    @Test
    @DisplayName("Comunicazioni e promemoria aprono la pagina della comunicazione")
    void comunicazione() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.PROMEMORIA_RICEVUTO, null, null, COMUNICAZIONE, null, null), RuoloUtente.OPT, VALIDITA);

        assertThat(avviso.titolo()).isEqualTo("Nuovo promemoria del Banco");
        assertThat(avviso.indirizzo()).isEqualTo("/comunicazioni/" + COMUNICAZIONE);
    }

    @Test
    @DisplayName("Le schede complete aprono il monitoraggio sul trimestre della notifica")
    void schedeComplete() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.SCHEDE_TRIMESTRE_COMPLETE, null, null, null, 2026, 3), RuoloUtente.BANCO, VALIDITA);

        assertThat(avviso.indirizzo()).isEqualTo("/banco/dashboard?anno=2026&trimestre=3#rendicontazione");
    }

    @Test
    @DisplayName("Il testo del record non contiene dati oltre a tipo, pagina e identificativo")
    void soloRiferimenti() {
        var notifica = notifica(TipoAvviso.ACCORDO_CONFERMATO, RICHIESTA, null, null, null, null);
        var avviso = AvvisoDispositivo.di(notifica, RuoloUtente.OPT, VALIDITA);

        assertThat(avviso.notificaId()).isEqualTo(notifica.id());
        assertThat(avviso.scadenza()).isEqualTo(ORA.plus(VALIDITA));
        assertThat(avviso.titolo() + avviso.testo() + avviso.indirizzo()).doesNotContain("Misura", "063049");
    }

    private static NotificaDaInviare notifica(TipoAvviso tipo, UUID richiesta, UUID contatto, UUID comunicazione,
            Integer anno, Integer trimestre) {
        return new NotificaDaInviare(UUID.randomUUID(), UUID.randomUUID(), tipo, ORA, false, richiesta, contatto,
                comunicazione, anno, trimestre);
    }
}
