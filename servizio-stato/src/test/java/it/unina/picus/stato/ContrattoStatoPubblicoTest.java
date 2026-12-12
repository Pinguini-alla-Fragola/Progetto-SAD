package it.unina.picus.stato;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Campi facoltativi di {@link ContrattoStatoPubblico}. Lo storico {@code componenti[].giorni} è datato dal campione:
 * la finestra di 90 giorni termina nel giorno italiano di {@code rilevatoIl}, non in quello in cui si legge la
 * risposta. Gli indicatori di disponibilità degli archivi possono mancare negli snapshot precedenti.
 * Tutte le date sono fisse, quindi l'esito non dipende dal giorno in cui girano i test.
 */
@DisplayName("#300 · Contratto pubblico: storico giorni e disponibilità degli archivi")
class ContrattoStatoPubblicoTest {
    /** 5 dicembre 2026 alle 23:59 in Italia (UTC+1): la finestra va dal 7 settembre al 5 dicembre. */
    private static final String PRIMA_DI_MEZZANOTTE = "2026-12-05T22:59:00Z";
    /** 6 dicembre 2026 alle 00:30 in Italia, ancora 5 dicembre in UTC: la finestra va dall'8 settembre al 6 dicembre. */
    private static final String DOPO_MEZZANOTTE = "2026-12-05T23:30:00Z";
    /** Un incidente in corso, con tutti i campi del contratto. */
    private static final String INCIDENTE = "[{\"id\":\"inc-1\",\"titolo\":\"Accesso lento\",\"impatto\":\"MINORE\","
        + "\"componenti\":[\"picus\"],\"iniziatoIl\":\"2026-12-04T09:00:00Z\",\"risoltoIl\":null,\"aggiornamenti\":[]}]";
    private static final String MANUTENZIONE = """
        [{"id":"man-1","titolo":"Aggiornamento","motivo":"Aggiornamento programmato","componenti":["picus"],
          "inizio":"2026-12-05T09:00:00Z","fine":"2026-12-05T10:00:00Z","fusoOrario":"Europe/Rome",
          "stato":"PROGRAMMATA","aggiornamenti":[]}]""";

    @Test
    @DisplayName("Campione delle 23:59 letto dopo mezzanotte: valgono i 90 giorni fino al giorno del campione")
    void letturaDopoMezzanotte() {
        String giorni = "{\"2026-09-07\":\"OPERATIVO\",\"2026-12-05\":\"DEGRADATO\"}";

        assertThatCode(() -> verifica(PRIMA_DI_MEZZANOTTE, giorni)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Una finestra piena di 90 giorni fino al giorno del campione è valida")
    void finestraPiena() {
        LocalDate ultimo = LocalDate.of(2026, 12, 5);
        String giorni = IntStream.range(0, ContrattoStatoPubblico.GIORNI_STORICO)
            .mapToObj(i -> "\"" + ultimo.minusDays(i) + "\":\"OPERATIVO\"")
            .collect(Collectors.joining(",", "{", "}"));

        assertThatCode(() -> verifica(PRIMA_DI_MEZZANOTTE, giorni)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "rilevatoIl {0}, data {1}")
    @CsvSource({
        "2026-12-05T22:59:00Z, 2026-09-06",
        "2026-12-05T22:59:00Z, 2026-12-06",
        "2026-12-05T23:30:00Z, 2026-09-07",
        "2026-12-05T23:30:00Z, 2026-12-07"})
    @DisplayName("Fuori dai 90 giorni del campione, prima o dopo, la data è rifiutata")
    void dataFuoriFinestra(String rilevatoIl, String data) {
        assertThatThrownBy(() -> verifica(rilevatoIl, "{\"" + data + "\":\"OPERATIVO\"}"))
            .isInstanceOf(AssertionError.class);
    }

    @Test
    @DisplayName("Il giorno del campione segue il calendario italiano, non UTC")
    void giornoItaliano() {
        assertThatCode(() -> verifica(DOPO_MEZZANOTTE, "{\"2026-12-06\":\"OPERATIVO\",\"2026-09-08\":\"OPERATIVO\"}"))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Senza storico la chiave può mancare o la mappa essere vuota, anche prima della prima rilevazione")
    void storicoAssenteOVuoto() {
        assertThatCode(() -> ContrattoStatoPubblico.verifica(stato("\"rilevatoIl\":null"))).doesNotThrowAnyException();
        assertThatCode(() -> ContrattoStatoPubblico.verifica(stato("\"rilevatoIl\":null,\"giorni\":{}")))
            .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "\"rilevatoIl\":\"2026-12-05T22:59:00Z\",\"giorni\":null",
        "\"rilevatoIl\":null,\"giorni\":{\"2026-12-05\":\"OPERATIVO\"}",
        "\"giorni\":{\"2026-12-05\":\"OPERATIVO\"}",
        "\"rilevatoIl\":\"2026-12-05T22:59:00Z\",\"giorni\":[]",
        "\"rilevatoIl\":\"2026-12-05T22:59:00Z\",\"giorni\":{\"2026-12-05\":\"GUASTO\"}",
        "\"rilevatoIl\":\"2026-12-05T22:59:00Z\",\"giorni\":{\"20261205\":\"OPERATIVO\"}",
        "\"rilevatoIl\":\"2026-12-05T22:59:00Z\",\"giorni\":{\"2026-11-31\":\"OPERATIVO\"}"})
    @DisplayName("Storico nullo, senza rilevatoIl o con date e stati non ammessi: rifiutato")
    void storicoFuoriContratto(String campi) {
        assertThatThrownBy(() -> ContrattoStatoPubblico.verifica(stato(campi))).isInstanceOf(AssertionError.class);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"", ",\"incidentiDisponibili\":true", ",\"incidentiDisponibili\":false"})
    @DisplayName("incidentiDisponibili può mancare, come negli snapshot precedenti, o valere true o false")
    void incidentiDisponibiliAmmessi(String campo) {
        assertThatCode(() -> ContrattoStatoPubblico.verifica(radice("[]", "[]", campo))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Con l'archivio leggibile gli incidenti si pubblicano")
    void incidentiConArchivioLeggibile() {
        String json = radice(INCIDENTE, "[]", ",\"incidentiDisponibili\":true,\"manutenzioniDisponibili\":false");
        assertThatCode(() -> ContrattoStatoPubblico.verifica(json)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"manutenzioniDisponibili\":true"})
    @DisplayName("Le manutenzioni leggibili restano visibili anche se l'archivio degli incidenti è illeggibile")
    void manutenzioniConArchivioLeggibile(String campo) {
        String json = radice("[]", MANUTENZIONE, ",\"incidentiDisponibili\":false" + campo);
        assertThatCode(() -> ContrattoStatoPubblico.verifica(json))
            .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un archivio manutenzioni illeggibile non può pubblicare una finestra")
    void manutenzioniConArchivioIlleggibile() {
        String json = radice("[]", MANUTENZIONE, ",\"manutenzioniDisponibili\":false");
        assertThatThrownBy(() -> ContrattoStatoPubblico.verifica(json)).isInstanceOf(AssertionError.class)
            .hasMessageContaining("manutenzioni con l'archivio non leggibile");
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', value = {
        "[]|,\"incidentiDisponibili\":null",
        "[]|,\"incidentiDisponibili\":\"true\"",
        "[]|,\"incidentiDisponibili\":1",
        "INCIDENTE|,\"incidentiDisponibili\":false",
        "[]|,\"manutenzioniDisponibili\":null",
        "[]|,\"manutenzioniDisponibili\":\"true\"",
        "[]|,\"manutenzioniDisponibili\":1",
        "[]|,\"incidentiSconosciuti\":true"})
    @DisplayName("La radice rifiuta indicatori non booleani, incidenti con archivio illeggibile e campi sconosciuti")
    void radiceFuoriContratto(String incidenti, String campo) {
        String elenco = "INCIDENTE".equals(incidenti) ? INCIDENTE : incidenti;
        assertThatThrownBy(() -> ContrattoStatoPubblico.verifica(radice(elenco, "[]", campo)))
            .isInstanceOf(AssertionError.class);
    }

    private static void verifica(String rilevatoIl, String giorni) {
        ContrattoStatoPubblico.verifica(stato("\"rilevatoIl\":\"" + rilevatoIl + "\",\"giorni\":" + giorni));
    }

    /** Risposta pubblica senza componenti, con gli eventi e gli eventuali indicatori di disponibilità. */
    private static String radice(String incidenti, String manutenzioni, String campiInPiu) {
        return "{\"riepilogo\":\"OPERATIVO\",\"ultimaRilevazione\":null,\"validoFinoA\":null,\"componenti\":[],"
            + "\"incidenti\":" + incidenti + ",\"manutenzioni\":" + manutenzioni + campiInPiu + "}";
    }

    /** Risposta pubblica con un solo componente, che riceve i campi indicati. */
    private static String stato(String campiDelComponente) {
        return "{\"riepilogo\":\"OPERATIVO\",\"ultimaRilevazione\":null,\"validoFinoA\":null,"
            + "\"componenti\":[{\"id\":\"picus\",\"nome\":\"PICUS\",\"stato\":\"OPERATIVO\"," + campiDelComponente
            + "}],\"incidenti\":[],\"manutenzioni\":[]}";
    }
}
