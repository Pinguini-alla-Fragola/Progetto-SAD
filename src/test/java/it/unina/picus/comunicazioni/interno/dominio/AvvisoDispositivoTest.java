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
import it.unina.picus.comunicazioni.interno.dominio.NotificaDaInviare.Dettagli;
import it.unina.picus.utenze.api.RuoloUtente;

/*
Avviso sul telefono di una notifica: stesso titolo e stessa pagina della campanella (centro-notifiche.js); il testo ha
solo dettagli che non riguardano persone. Tecniche: classi di equivalenza sui tipi notificabili e no, sui riferimenti
della notifica (contatto, pratica, comunicazione, trimestre), sui ruoli e sui dettagli presenti, assenti o vuoti; valori
limite sull'anno dell'appuntamento e sul numero degli allegati.
*/
@Tag("unit")
@DisplayName("Avviso sul dispositivo di una notifica")
class AvvisoDispositivoTest {

    private static final Instant ORA = Instant.parse("2026-12-11T17:00:00Z");
    private static final Duration VALIDITA = Duration.ofHours(1);
    private static final UUID RICHIESTA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID CONTATTO = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID COMUNICAZIONE = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final Dettagli PRATICA = new Dettagli("Accoglienza e ascolto", "F799", null, 0);
    /** Giovedì 17 dicembre 2026 alle 10:30 di Roma. */
    private static final Dettagli CON_APPUNTAMENTO = new Dettagli("Accoglienza e ascolto", "F799",
            Instant.parse("2026-12-17T09:30:00Z"), 0);

    @ParameterizedTest(name = "{0} ha un titolo e, senza dettagli, il testo generico")
    @EnumSource(value = TipoAvviso.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"RISPOSTA_TARDIVA", "SCHEDE_TRIMESTRE_RIAPERTO", "AZIONE_ASSISTENTE"})
    void ogniNotificaHaTitolo(TipoAvviso tipo) {
        AvvisoDispositivo avviso = AvvisoDispositivo.di(notifica(tipo, RICHIESTA, null, null, null, null),
                RuoloUtente.OPT, VALIDITA, null);

        assertThat(avviso.titolo()).isNotBlank().doesNotContain("Notifica");
        assertThat(avviso.testo()).isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
        assertThat(avviso.indirizzo()).startsWith("/").doesNotContain("//");
    }

    @Test
    @DisplayName("L'azione di un assistente ha un testo fisso senza dettagli, apre «Assistenti AI» e dura al massimo "
            + "dieci minuti")
    void azioneAssistente() {
        var notifica = notifica(TipoAvviso.AZIONE_ASSISTENTE, null, null, null, null, null);
        var avviso = AvvisoDispositivo.di(notifica, RuoloUtente.OPERATORE, VALIDITA, null);

        assertThat(avviso.titolo()).isEqualTo("Azione da confermare");
        assertThat(avviso.testo())
                .isEqualTo("Il tuo assistente ha preparato un’azione: controllala e confermala in PICUS.");
        assertThat(avviso.indirizzo()).isEqualTo("/assistenti");
        assertThat(avviso.scadenza()).isEqualTo(ORA.plus(Duration.ofMinutes(10)));
        assertThat(AvvisoDispositivo.di(notifica, RuoloUtente.OPERATORE, Duration.ofMinutes(5), null).scadenza())
                .isEqualTo(ORA.plus(Duration.ofMinutes(5)));
    }

    @Test
    @DisplayName("Un avviso che non è una notifica del centro notifiche non diventa un avviso sul telefono")
    void nonNotificabile() {
        var notifica = notifica(TipoAvviso.RISPOSTA_TARDIVA, RICHIESTA, CONTATTO, null, null, null);

        assertThatThrownBy(() -> AvvisoDispositivo.di(notifica, RuoloUtente.OPT, VALIDITA, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Il contatto di disponibilità apre la pagina del contatto, prima della pratica")
    void contatto() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.RICHIESTA_DISPONIBILITA, RICHIESTA, CONTATTO, null, null, null),
                RuoloUtente.OPERATORE, VALIDITA, null);

        assertThat(avviso.titolo()).isEqualTo("Nuova richiesta di disponibilità");
        assertThat(avviso.indirizzo()).isEqualTo("/richieste/contatti/" + CONTATTO);
    }

    @Test
    @DisplayName("La pratica riporta il Banco alla coda e gli altri alla loro vista, se ne hanno una")
    void pratica() {
        var proposta = notifica(TipoAvviso.PROPOSTA_APPUNTAMENTO, RICHIESTA, null, null, null, null);
        var accordo = notifica(TipoAvviso.ACCORDO_CONFERMATO, RICHIESTA, null, null, null, null);

        assertThat(AvvisoDispositivo.di(proposta, RuoloUtente.BANCO, VALIDITA, null).indirizzo())
                .isEqualTo("/richieste/" + RICHIESTA + "?da=coda");
        assertThat(AvvisoDispositivo.di(proposta, RuoloUtente.OPT, VALIDITA, null).indirizzo())
                .isEqualTo("/richieste/" + RICHIESTA + "?da=assegnazioni");
        assertThat(AvvisoDispositivo.di(accordo, RuoloUtente.OPERATORE, VALIDITA, null).indirizzo())
                .isEqualTo("/richieste/" + RICHIESTA);
        assertThat(AvvisoDispositivo.di(
                notifica(TipoAvviso.RICHIESTA_RIFIUTATA, RICHIESTA, null, null, null, null), RuoloUtente.OPT, VALIDITA, null)
                .indirizzo()).isEqualTo("/richieste/" + RICHIESTA + "?da=mie");
    }

    @Test
    @DisplayName("Comunicazioni e promemoria aprono la pagina della comunicazione")
    void comunicazione() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.PROMEMORIA_RICEVUTO, null, null, COMUNICAZIONE, null, null), RuoloUtente.OPT, VALIDITA, null);

        assertThat(avviso.titolo()).isEqualTo("Nuovo promemoria del Banco");
        assertThat(avviso.indirizzo()).isEqualTo("/comunicazioni/" + COMUNICAZIONE);
    }

    @Test
    @DisplayName("Il trimestre riaperto ha titolo e testo approvati dal committente e apre il monitoraggio del trimestre")
    void trimestreRiaperto() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.SCHEDE_TRIMESTRE_RIAPERTO, null, null, null, 2026, 3), RuoloUtente.BANCO,
                VALIDITA, null);

        assertThat(avviso.titolo()).isEqualTo("Nuove schede operatore da ricevere");
        assertThat(avviso.testo()).isEqualTo(
                "Per il trimestre indicato risultano nuove schede da ricevere. Consulta il riepilogo aggiornato.");
        assertThat(avviso.indirizzo()).isEqualTo("/banco/dashboard?anno=2026&trimestre=3#rendicontazione");
    }

    @Test
    @DisplayName("Le schede complete aprono il monitoraggio sul trimestre della notifica")
    void schedeComplete() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.SCHEDE_TRIMESTRE_COMPLETE, null, null, null, 2026, 3), RuoloUtente.BANCO, VALIDITA, null);

        assertThat(avviso.indirizzo()).isEqualTo("/banco/dashboard?anno=2026&trimestre=3#rendicontazione");
    }

    @Test
    @DisplayName("Senza dettagli l'avviso ha il testo generico, l'ora dell'evento e la scadenza")
    void senzaDettagli() {
        var notifica = notifica(TipoAvviso.ACCORDO_CONFERMATO, RICHIESTA, null, null, null, null);
        var avviso = AvvisoDispositivo.di(notifica, RuoloUtente.OPT, VALIDITA, null);

        assertThat(avviso.notificaId()).isEqualTo(notifica.id());
        assertThat(avviso.testo()).isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
        assertThat(avviso.avvenutaIl()).isEqualTo(ORA);
        assertThat(avviso.scadenza()).isEqualTo(ORA.plus(VALIDITA));
    }

    @Test
    @DisplayName("La richiesta di disponibilità mostra misura e comune, poi cosa chiede il Banco")
    void disponibilita() {
        var avviso = AvvisoDispositivo.di(conDettagli(TipoAvviso.RICHIESTA_DISPONIBILITA, PRATICA),
                RuoloUtente.OPT, VALIDITA, "Pozzuoli");

        assertThat(avviso.testo())
                .isEqualTo("Accoglienza e ascolto · Pozzuoli\nIl Banco ti chiede se puoi occupartene.");
    }

    @Test
    @DisplayName("Il ritiro e le risposte al Banco mostrano la pratica e il passo successivo")
    void ritiroERisposte() {
        assertThat(testo(TipoAvviso.CONTATTO_RITIRATO, PRATICA, RuoloUtente.OPERATORE))
                .isEqualTo("Accoglienza e ascolto · Pozzuoli\nIl Banco non aspetta più la tua risposta.");
        assertThat(testo(TipoAvviso.RISPOSTA_DISPONIBILE, PRATICA, RuoloUtente.BANCO))
                .isEqualTo("Accoglienza e ascolto · Pozzuoli\nPuoi assegnargli la richiesta.");
        assertThat(testo(TipoAvviso.RISPOSTA_NON_DISPONIBILE, PRATICA, RuoloUtente.BANCO))
                .isEqualTo("Accoglienza e ascolto · Pozzuoli\nInterpella un altro erogatore.");
        assertThat(testo(TipoAvviso.RICHIESTA_RIFIUTATA, PRATICA, RuoloUtente.OPT))
                .isEqualTo("Accoglienza e ascolto · Pozzuoli\nIl Banco non ha trovato una soluzione praticabile.");
    }

    @Test
    @DisplayName("La proposta mostra prima data e ora di Roma, poi la pratica e cosa fare")
    void proposta() {
        assertThat(testo(TipoAvviso.PROPOSTA_APPUNTAMENTO, CON_APPUNTAMENTO, RuoloUtente.OPERATORE))
                .isEqualTo("Giovedì 17 dicembre alle 10:30\n"
                        + "Accoglienza e ascolto · Pozzuoli. Accettala o proponi un’altra data.");
    }

    @Test
    @DisplayName("Dopo l'assenso solo il Banco può confermare: il testo cambia con il ruolo")
    void assenso() {
        assertThat(testo(TipoAvviso.PROPOSTA_ACCETTATA, CON_APPUNTAMENTO, RuoloUtente.BANCO))
                .endsWith("Pozzuoli. Ora puoi confermare l’appuntamento.");
        assertThat(testo(TipoAvviso.PROPOSTA_ACCETTATA, CON_APPUNTAMENTO, RuoloUtente.OPT))
                .startsWith("Giovedì 17 dicembre alle 10:30\n")
                .endsWith("Pozzuoli. Il Banco confermerà l’appuntamento.");
    }

    @Test
    @DisplayName("L'accordo e l'annullamento mostrano l'appuntamento; senza appuntamento resta la pratica")
    void accordoEAnnullamento() {
        assertThat(testo(TipoAvviso.ACCORDO_CONFERMATO, CON_APPUNTAMENTO, RuoloUtente.OPT))
                .isEqualTo("Appuntamento giovedì 17 dicembre alle 10:30\nAccoglienza e ascolto · Pozzuoli.");
        assertThat(testo(TipoAvviso.RICHIESTA_ANNULLATA, CON_APPUNTAMENTO, RuoloUtente.OPERATORE))
                .isEqualTo("Accoglienza e ascolto · Pozzuoli\n"
                        + "Appuntamento annullato: giovedì 17 dicembre alle 10:30.");
        assertThat(testo(TipoAvviso.RICHIESTA_ANNULLATA, PRATICA, RuoloUtente.BANCO))
                .isEqualTo("Accoglienza e ascolto · Pozzuoli");
    }

    @Test
    @DisplayName("Una misura rinominata dal Banco o fuori dal progetto non compare: resta il comune")
    void misuraSenzaEtichetta() {
        assertThat(testo(TipoAvviso.RISPOSTA_DISPONIBILE, new Dettagli("Spesa per Maria Esposito", "F799", null, 0),
                RuoloUtente.BANCO)).isEqualTo("Richiesta da Pozzuoli\nPuoi assegnargli la richiesta.");
        assertThat(testo(TipoAvviso.RICHIESTA_RIFIUTATA, new Dettagli("Altro", "F799", null, 0), RuoloUtente.OPT))
                .isEqualTo("Richiesta da Pozzuoli\nIl Banco non ha trovato una soluzione praticabile.");
        assertThat(testo(TipoAvviso.CONTATTO_RITIRATO, new Dettagli("  accoglienza   E ascolto ", "F799", null, 0),
                RuoloUtente.OPERATORE))
                .isEqualTo("Accoglienza e ascolto · Pozzuoli\nIl Banco non aspetta più la tua risposta.");
    }

    @Test
    @DisplayName("Un appuntamento di un altro anno mostra anche l'anno")
    void appuntamentoNellAnnoDopo() {
        var gennaio = new Dettagli("Accoglienza e ascolto", "F799", Instant.parse("2027-01-07T08:00:00Z"), 0);

        assertThat(testo(TipoAvviso.ACCORDO_CONFERMATO, gennaio, RuoloUtente.OPT))
                .startsWith("Appuntamento giovedì 7 gennaio 2027 alle 09:00\n");
    }

    @Test
    @DisplayName("Con dettagli parziali resta quello che c'è: misura, comune o data; senza nulla il testo generico")
    void dettagliParziali() {
        var soloComune = new Dettagli(null, "F799", null, 0);
        var misuraVuota = new Dettagli("  ", "F799", Instant.parse("2026-12-17T09:30:00Z"), 0);

        assertThat(AvvisoDispositivo.di(conDettagli(TipoAvviso.RISPOSTA_DISPONIBILE, PRATICA), RuoloUtente.BANCO,
                VALIDITA, null).testo()).isEqualTo("Accoglienza e ascolto\nPuoi assegnargli la richiesta.");
        assertThat(testo(TipoAvviso.RISPOSTA_DISPONIBILE, soloComune, RuoloUtente.BANCO))
                .isEqualTo("Richiesta da Pozzuoli\nPuoi assegnargli la richiesta.");
        assertThat(testo(TipoAvviso.PROPOSTA_APPUNTAMENTO, soloComune, RuoloUtente.BANCO))
                .isEqualTo("Richiesta da Pozzuoli. Accettala o proponi un’altra data.");
        assertThat(AvvisoDispositivo.di(conDettagli(TipoAvviso.PROPOSTA_APPUNTAMENTO, misuraVuota),
                RuoloUtente.OPERATORE, VALIDITA, null).testo())
                .isEqualTo("Giovedì 17 dicembre alle 10:30\nAccettala o proponi un’altra data.");
        assertThat(AvvisoDispositivo.di(conDettagli(TipoAvviso.RISPOSTA_DISPONIBILE, soloComune), RuoloUtente.BANCO,
                VALIDITA, null).testo()).isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
    }

    @Test
    @DisplayName("Una comunicazione e una richiesta senza dettagli hanno il testo generico, non l'azione da sola")
    void senzaDettagliNiente() {
        assertThat(testo(TipoAvviso.COMUNICAZIONE_RICEVUTA, Dettagli.NESSUNO, RuoloUtente.OPT))
                .isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
        assertThat(testo(TipoAvviso.PROMEMORIA_RICEVUTO, Dettagli.NESSUNO, RuoloUtente.OPERATORE))
                .isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
        assertThat(AvvisoDispositivo.di(notifica(TipoAvviso.RICHIESTA_DISPONIBILITA, null, CONTATTO, null, null, null),
                RuoloUtente.OPT, VALIDITA, null).testo()).isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
        assertThat(testo(TipoAvviso.PROPOSTA_ACCETTATA, Dettagli.NESSUNO, RuoloUtente.BANCO))
                .isEqualTo(AvvisoDispositivo.TESTO_GENERICO);
    }

    @Test
    @DisplayName("Comunicazioni e promemoria con allegati ne mostrano il numero e rimandano a PICUS")
    void allegati() {
        assertThat(testo(TipoAvviso.COMUNICAZIONE_RICEVUTA, comunicazione(2), RuoloUtente.OPT))
                .isEqualTo("Con 2 allegati.\nTocca per leggerla in PICUS.");
        assertThat(testo(TipoAvviso.COMUNICAZIONE_RICEVUTA, comunicazione(1), RuoloUtente.OPERATORE))
                .isEqualTo("Con 1 allegato.\nTocca per leggerla in PICUS.");
        assertThat(testo(TipoAvviso.PROMEMORIA_RICEVUTO, comunicazione(3), RuoloUtente.OPERATORE))
                .isEqualTo("Con 3 allegati.\nTocca per leggerlo in PICUS.");
    }

    @Test
    @DisplayName("Le schede complete dicono il trimestre")
    void testoSchede() {
        var avviso = AvvisoDispositivo.di(
                notifica(TipoAvviso.SCHEDE_TRIMESTRE_COMPLETE, null, null, null, 2026, 4), RuoloUtente.BANCO, VALIDITA,
                null);

        assertThat(avviso.testo()).isEqualTo("Tutti gli operatori hanno inviato la scheda del 4° trimestre 2026.");
    }

    private static String testo(TipoAvviso tipo, Dettagli dettagli, RuoloUtente ruolo) {
        return AvvisoDispositivo.di(conDettagli(tipo, dettagli), ruolo, VALIDITA,
                dettagli.comuneCodice() == null ? null : "Pozzuoli").testo();
    }

    private static Dettagli comunicazione(int allegati) {
        return new Dettagli(null, null, null, allegati);
    }

    private static NotificaDaInviare conDettagli(TipoAvviso tipo, Dettagli dettagli) {
        boolean comunicazione = tipo == TipoAvviso.COMUNICAZIONE_RICEVUTA || tipo == TipoAvviso.PROMEMORIA_RICEVUTO;
        return new NotificaDaInviare(UUID.randomUUID(), UUID.randomUUID(), tipo, ORA, false,
                comunicazione ? null : RICHIESTA, null, comunicazione ? COMUNICAZIONE : null, null, null, dettagli);
    }

    private static NotificaDaInviare notifica(TipoAvviso tipo, UUID richiesta, UUID contatto, UUID comunicazione,
            Integer anno, Integer trimestre) {
        return new NotificaDaInviare(UUID.randomUUID(), UUID.randomUUID(), tipo, ORA, false, richiesta, contatto,
                comunicazione, anno, trimestre, Dettagli.NESSUNO);
    }
}
