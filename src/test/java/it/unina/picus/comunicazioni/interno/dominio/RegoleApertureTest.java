package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Regole della misurazione delle aperture (#262): codici, mese di Roma, finestre e conservazione. */
@Tag("issue-322")
@Tag("unit")
@DisplayName("Regole della misurazione delle aperture delle email")
class RegoleApertureTest {

    @Test
    @DisplayName("Il codice dell'immagine è casuale, lungo 43 caratteri URL-safe, e si conserva solo l'impronta")
    void codiceCasualeEImpronta() {
        Set<String> codici = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String codice = RegoleAperture.nuovoCodice();
            assertThat(RegoleAperture.formaValida(codice)).as(codice).isTrue();
            codici.add(codice);
        }
        String codice = codici.iterator().next();

        assertThat(codici).hasSize(200);
        assertThat(RegoleAperture.impronta(codice)).hasSize(64).matches("[0-9a-f]{64}")
                .isEqualTo(RegoleAperture.impronta(codice)).doesNotContain(codice);
    }

    @ParameterizedTest(name = "«{0}» non è un codice")
    @NullAndEmptySource
    @ValueSource(strings = {"abc", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA/",
        "../../AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
    void formaNonValida(String codice) {
        assertThat(RegoleAperture.formaValida(codice)).isFalse();
    }

    @ParameterizedTest(name = "{0} → mese {1}")
    @CsvSource({
        "2026-11-30T22:59:59Z, 2026-11-01",
        "2026-11-30T23:00:00Z, 2026-12-01",
        "2026-03-31T21:59:59Z, 2026-03-01",
        "2026-03-31T22:00:00Z, 2026-04-01",
        "2026-12-31T22:59:59Z, 2026-12-01",
        "2026-12-31T23:00:00Z, 2027-01-01"})
    @DisplayName("Il mese dell'invio è quello dell'ora di Roma, con ora legale e solare")
    void meseDiRoma(Instant istante, LocalDate mese) {
        assertThat(RegoleAperture.meseDi(istante)).isEqualTo(mese);
    }

    @Test
    @DisplayName("Il riepilogo di un mese diventa definitivo 168 ore dopo la mezzanotte di Roma che lo chiude")
    void definitivoDopoLaChiusura() {
        assertThat(RegoleAperture.definitivoDal(LocalDate.of(2026, 11, 1)))
                .isEqualTo(Instant.parse("2026-12-07T23:00:00Z"));
        assertThat(RegoleAperture.definitivoDal(LocalDate.of(2026, 3, 1)))
                .as("aprile in ora legale").isEqualTo(Instant.parse("2026-04-07T22:00:00Z"));
    }

    @Test
    @DisplayName("Gli aggregati restano per 12 mesi dopo la chiusura del mese d'invio")
    void conservazioneDodiciMesi() {
        // Novembre 2025 chiude il 1° dicembre 2025: resta fino al 30 novembre 2026 compreso.
        assertThat(RegoleAperture.primoMeseConservato(Instant.parse("2026-11-30T22:59:59Z")))
                .isEqualTo(LocalDate.of(2025, 11, 1));
        assertThat(RegoleAperture.primoMeseConservato(Instant.parse("2026-11-30T23:00:00Z")))
                .isEqualTo(LocalDate.of(2025, 12, 1));
    }

    @Test
    @DisplayName("La chiave per la soglia cambia con mese, genere e account e non contiene l'identificativo")
    void chiaveDelDestinatario() {
        UUID account = UUID.randomUUID();
        GruppoAperture novembre = new GruppoAperture(LocalDate.of(2026, 11, 1), GenereComunicazione.COMUNICAZIONE);
        String chiave = RegoleAperture.chiaveDestinatario(novembre, account);

        assertThat(chiave).hasSize(64).doesNotContain(account.toString())
                .isEqualTo(RegoleAperture.chiaveDestinatario(
                        new GruppoAperture(LocalDate.of(2026, 11, 20), GenereComunicazione.COMUNICAZIONE), account));
        assertThat(Set.of(chiave,
                RegoleAperture.chiaveDestinatario(new GruppoAperture(novembre.mese(), GenereComunicazione.PROMEMORIA),
                        account),
                RegoleAperture.chiaveDestinatario(new GruppoAperture(LocalDate.of(2026, 12, 1),
                        GenereComunicazione.COMUNICAZIONE), account),
                RegoleAperture.chiaveDestinatario(novembre, UUID.randomUUID()))).hasSize(4);
    }
}
