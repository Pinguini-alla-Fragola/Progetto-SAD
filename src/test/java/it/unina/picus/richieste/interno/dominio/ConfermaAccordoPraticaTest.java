package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.AccordoADistanza;
import it.unina.picus.richieste.api.RichiesteApi.AccordoInPresenza;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.DettagliAccordo;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/**
 * Test di unità della #327 sulla conferma dell'accordo nel dominio della pratica (story #264, criteri 3, 4 e 5).
 *
 * La #264 è stata chiusa come non pianificata il 09/12/2026 e la PR #443 ha tolto le fasce di disponibilità delle
 * OPT: i criteri della #264 restano solo come riferimento per ciò che è ancora verificabile. Il Banco scrive a mano
 * data e ora
 * dell'appuntamento e le conferma. Restano da collaudare le regole che la #327 cita nei rischi: la data è libera
 * (nessun giorno o orario imposto da un calendario), la modalità segue quella già consentita per l'erogatore
 * assegnato (a distanza solo per il Centro PICUS, finché la regola sul remoto non viene estesa) e solo una pratica
 * In programmazione con un erogatore assegnato si conferma. Le ricorrenze del criterio 1 della #264 non esistono
 * più e non hanno test.
 *
 * Tecniche. Classi di equivalenza su stato della pratica, ambito dell'assegnazione e modalità dell'accordo
 * (tabella decisionale ambito x modalità); valori limite sulla data intorno all'istante della conferma, al
 * nanosecondo, perché il confronto avviene prima del troncamento al microsecondo; giorni e orari che nessuna fascia
 * settimanale avrebbe previsto.
 */
@Tag("task-327")
@Tag("unit")
@DisplayName("#327 Conferma dell'accordo con data e ora scritte dal Banco")
class ConfermaAccordoPraticaTest {

    /** Istante della conferma usato in tutti i casi. */
    private static final Instant ORA = Instant.parse("2030-03-01T09:00:00Z");
    private static final UUID EROGATORE = UUID.randomUUID();
    private static final URI LINK = URI.create("https://videochiamata.example/stanza-327");

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "2030-03-17T05:47:00Z", // domenica alle 06:47 di Roma
        "2030-03-16T22:59:00Z", // sabato alle 23:59 di Roma
        "2030-03-17T23:00:00Z", // lunedì alle 00:00 di Roma
        "2030-08-15T10:13:27Z"  // Ferragosto, con i secondi
    })
    @DisplayName("Criterio 4 - qualunque data e ora futura scritta dal Banco conferma l'accordo in presenza")
    void dataLiberaInPresenza(String dataOra) {
        var pratica = inProgrammazione(AmbitoContatto.STESSO_COMUNE);
        var accordo = inPresenza(Instant.parse(dataOra));

        var confermata = pratica.conferma(accordo, ORA);

        assertThat(confermata.stato()).isEqualTo(StatoRichiesta.CONFERMATA);
        assertThat(confermata.accordo()).isEqualTo(accordo);
    }

    @ParameterizedTest(name = "ambito {0}")
    @EnumSource(value = AmbitoContatto.class, names = {"STESSO_COMUNE", "COMUNE_LIMITROFO"})
    @DisplayName("Criterio 3 - con un erogatore locale la conferma in presenza tiene erogatore, ambito e dati della pratica")
    void inPresenzaConErogatoreLocale(AmbitoContatto ambito) {
        var pratica = inProgrammazione(ambito);

        var confermata = pratica.conferma(inPresenza(ORA.plusSeconds(3600)), ORA);

        assertThat(confermata.stato()).isEqualTo(StatoRichiesta.CONFERMATA);
        assertThat(confermata.erogatoreId()).isEqualTo(EROGATORE);
        assertThat(confermata.erogatoreAmbito()).isEqualTo(ambito);
        assertThat(confermata).usingRecursiveComparison().ignoringFields("stato", "accordo").isEqualTo(pratica);
        assertThat(pratica.stato()).as("la pratica di partenza non cambia").isEqualTo(StatoRichiesta.IN_PROGRAMMAZIONE);
        assertThat(pratica.accordo()).as("la pratica di partenza resta senza accordo").isNull();
    }

    @Test
    @DisplayName("Criterio 3 - con il Centro PICUS assegnato a distanza la conferma a distanza riesce")
    void aDistanzaConCentroPicus() {
        var pratica = inProgrammazione(AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
        var accordo = new AccordoADistanza(ORA.plusSeconds(3600), LINK);

        var confermata = pratica.conferma(accordo, ORA);

        assertThat(confermata.stato()).isEqualTo(StatoRichiesta.CONFERMATA);
        assertThat(confermata.accordo()).isEqualTo(accordo);
        assertThat(confermata.erogatoreAmbito()).isEqualTo(AmbitoContatto.CENTRO_PICUS_A_DISTANZA);
    }

    @ParameterizedTest(name = "ambito {0}")
    @EnumSource(value = AmbitoContatto.class, names = {"STESSO_COMUNE", "COMUNE_LIMITROFO"})
    @DisplayName("Regola sul remoto non estesa - con un erogatore locale l'accordo a distanza è un errore sulla modalità")
    void aDistanzaConErogatoreLocale(AmbitoContatto ambito) {
        var pratica = inProgrammazione(ambito);

        assertThatThrownBy(() -> pratica.conferma(new AccordoADistanza(ORA.plusSeconds(3600), LINK), ORA))
            .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                errore -> assertThat(errore.campi()).containsOnlyKeys("modalita"));
    }

    @Test
    @DisplayName("Regola sul remoto non estesa - con il Centro PICUS a distanza l'accordo in presenza è un errore sulla modalità")
    void inPresenzaConCentroPicus() {
        var pratica = inProgrammazione(AmbitoContatto.CENTRO_PICUS_A_DISTANZA);

        assertThatThrownBy(() -> pratica.conferma(inPresenza(ORA.plusSeconds(3600)), ORA))
            .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                errore -> assertThat(errore.campi()).containsOnlyKeys("modalita"));
    }

    @Test
    @DisplayName("Valore limite - una data uguale all'istante della conferma è ammessa")
    void dataUgualeAllaConferma() {
        var confermata = inProgrammazione(AmbitoContatto.STESSO_COMUNE).conferma(inPresenza(ORA), ORA);

        assertThat(confermata.accordo()).isEqualTo(inPresenza(ORA));
    }

    @Test
    @DisplayName("Valore limite - una data un nanosecondo prima della conferma è già passata")
    void dataUnNanosecondoPrima() {
        var pratica = inProgrammazione(AmbitoContatto.STESSO_COMUNE);

        assertThatThrownBy(() -> pratica.conferma(inPresenza(ORA.minusNanos(1)), ORA))
            .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                errore -> assertThat(errore.campi()).containsOnlyKeys("dataOra"));
    }

    @Test
    @DisplayName("Valore limite - una data un nanosecondo dopo la conferma è ammessa e si salva troncata all'istante della conferma")
    void dataUnNanosecondoDopo() {
        var confermata = inProgrammazione(AmbitoContatto.STESSO_COMUNE).conferma(inPresenza(ORA.plusNanos(1)), ORA);

        assertThat(confermata.stato()).isEqualTo(StatoRichiesta.CONFERMATA);
        assertThat(((AccordoInPresenza) confermata.accordo()).dataOra()).isEqualTo(ORA);
    }

    @Test
    @DisplayName("La data scritta si conserva alla precisione del database, il microsecondo")
    void dataAlMicrosecondo() {
        Instant scritta = Instant.parse("2030-03-17T05:47:12.123456789Z");

        var confermata = inProgrammazione(AmbitoContatto.STESSO_COMUNE).conferma(inPresenza(scritta), ORA);

        assertThat(((AccordoInPresenza) confermata.accordo()).dataOra())
            .isEqualTo(Instant.parse("2030-03-17T05:47:12.123456Z"));
    }

    @Test
    @DisplayName("Criterio 4 - senza data e ora l'errore è sul campo dataOra insieme agli altri campi mancanti")
    void senzaDataOra() {
        var pratica = inProgrammazione(AmbitoContatto.STESSO_COMUNE);
        var senzaData = new AccordoInPresenza(null, "Sede di prova", "Referente", "Sintetico", " ");

        assertThatThrownBy(() -> pratica.conferma(senzaData, ORA))
            .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                errore -> assertThat(errore.campi()).containsOnlyKeys("dataOra", "telefonoReferente"));
    }

    @Test
    @DisplayName("Senza modalità l'errore è sul campo modalita")
    void senzaModalita() {
        var pratica = inProgrammazione(AmbitoContatto.STESSO_COMUNE);

        assertThatThrownBy(() -> pratica.conferma(null, ORA))
            .isInstanceOfSatisfying(DatiRichiestaNonValidiException.class,
                errore -> assertThat(errore.campi()).containsOnlyKeys("modalita"));
    }

    @Test
    @DisplayName("Senza erogatore assegnato la conferma è in conflitto")
    void senzaErogatore() {
        var pratica = pratica(StatoRichiesta.IN_PROGRAMMAZIONE, null, null, null);

        assertThatThrownBy(() -> pratica.conferma(inPresenza(ORA.plusSeconds(3600)), ORA))
            .isInstanceOf(ConflittoRichiestaException.class);
    }

    @ParameterizedTest(name = "da {0}")
    @EnumSource(value = StatoRichiesta.class, names = "IN_PROGRAMMAZIONE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Fuori da In programmazione la conferma è in conflitto, anche con un erogatore assegnato")
    void fuoriDaInProgrammazione(StatoRichiesta stato) {
        var pratica = pratica(stato, EROGATORE, AmbitoContatto.STESSO_COMUNE, null);

        assertThatThrownBy(() -> pratica.conferma(inPresenza(ORA.plusSeconds(3600)), ORA))
            .isInstanceOf(ConflittoRichiestaException.class);
    }

    @Test
    @DisplayName("Criterio 5 - un accordo già confermato non si riscrive con una nuova conferma e resta quello approvato")
    void accordoConfermatoNonSiRiscrive() {
        var approvato = inPresenza(Instant.parse("2030-03-20T09:30:00Z"));
        var confermata = inProgrammazione(AmbitoContatto.STESSO_COMUNE).conferma(approvato, ORA);

        assertThatThrownBy(() -> confermata.conferma(inPresenza(Instant.parse("2030-03-21T15:00:00Z")), ORA))
            .isInstanceOf(ConflittoRichiestaException.class);
        assertThat(confermata.accordo()).isEqualTo(approvato);
    }

    private static RichiestaDiMisura inProgrammazione(AmbitoContatto ambito) {
        return pratica(StatoRichiesta.IN_PROGRAMMAZIONE, EROGATORE, ambito, null);
    }

    private static RichiestaDiMisura pratica(StatoRichiesta stato, UUID erogatore, AmbitoContatto ambito,
                                             DettagliAccordo accordo) {
        return new RichiestaDiMisura(UUID.fromString("00000000-0000-0000-0000-000000000327"), UUID.randomUUID(), 1L,
            TipoDestinatario.PERSONA, "napoli", "Descrizione sintetica", Instant.parse("2030-02-01T09:00:00Z"),
            stato, erogatore, accordo, null, ambito);
    }

    private static AccordoInPresenza inPresenza(Instant dataOra) {
        return new AccordoInPresenza(dataOra, "Sede di prova, via Sintetica 1", "Referente", "Sintetico",
            "+39 081 000 0000");
    }
}
