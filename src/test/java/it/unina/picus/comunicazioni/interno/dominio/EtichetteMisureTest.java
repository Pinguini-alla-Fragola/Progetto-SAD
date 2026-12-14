package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/*
Etichette fisse delle misure per le notifiche sul telefono. Tecniche: classi di equivalenza sul nome registrato
(misura del progetto, stessa misura con maiuscole e spazi diversi, «Altro», nome cambiato o nuovo, nome con un dato
personale, nullo o vuoto).
*/
@Tag("unit")
@DisplayName("Etichette delle misure nelle notifiche")
class EtichetteMisureTest {

    @ParameterizedTest(name = "«{0}» ha la sua etichetta")
    @ValueSource(strings = {"Accoglienza e ascolto", "Informazione consulenza e orientamento",
        "Accompagnamento ai servizi", "Sostegno psicologico", "Educativa alimentare", "Gestione del bilancio familiare",
        "Sostegno scolastico", "Sostegno educativo agli adulti", "Orientamento alla ricerca di lavoro",
        "Prima assistenza medica", "Tutela legale"})
    void misureDelProgetto(String nome) {
        assertThat(EtichetteMisure.di(nome)).isEqualTo(nome);
    }

    @Test
    @DisplayName("Maiuscole e spazi diversi danno l'etichetta fissa, non il nome registrato")
    void stessaMisuraScrittaDiversamente() {
        assertThat(EtichetteMisure.di("  TUTELA   legale\t")).isEqualTo("Tutela legale");
    }

    @ParameterizedTest(name = "«{0}» non ha etichetta")
    @ValueSource(strings = {"Altro", "Spesa per Maria Esposito", "Accoglienza e ascolto di Maria",
        "Tutela legale 333 000 0000", "Nuova misura"})
    void senzaEtichetta(String nome) {
        assertThat(EtichetteMisure.di(nome)).isNull();
    }

    @ParameterizedTest(name = "nome «{0}»")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void nomeAssente(String nome) {
        assertThat(EtichetteMisure.di(nome)).isNull();
    }
}
