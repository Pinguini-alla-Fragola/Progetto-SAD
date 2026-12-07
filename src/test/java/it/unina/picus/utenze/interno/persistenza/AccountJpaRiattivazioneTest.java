package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

@Tag("unit")
@DisplayName("Revoca, riattivazione e cambio email di un account")
class AccountJpaRiattivazioneTest {

    private static final Instant REVOCA = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    @DisplayName("La revoca registra quando è avvenuta; la riattivazione la cancella e cambia la versione delle credenziali")
    void riattivaUnAccountAttivo() {
        AccountJpa account = attivo();
        long versione = account.getVersioneCredenziali();
        account.revoca(REVOCA);
        assertThat(account.getRevocatoIl()).isEqualTo(REVOCA);

        assertThat(account.riattiva()).isEqualTo(StatoUtenza.ATTIVO);
        assertThat(account.isAttivo()).isTrue();
        assertThat(account.getRevocatoIl()).isNull();
        assertThat(account.getVersioneCredenziali()).isGreaterThan(versione);
    }

    @Test
    @DisplayName("Un account revocato prima dell'attivazione torna in attesa di attivazione")
    void riattivaUnAccountMaiAttivato() {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("attesa@picus.test", "OPT in attesa", RuoloUtente.OPT);
        account.revoca(REVOCA);

        assertThat(account.riattiva()).isEqualTo(StatoUtenza.IN_ATTESA_DI_ATTIVAZIONE);
        assertThat(account.isInAttesaDiAttivazione()).isTrue();
    }

    @Test
    @DisplayName("Si riattiva solo un account revocato e si revoca una volta sola")
    void transizioniNonAmmesse() {
        AccountJpa account = attivo();
        assertThatThrownBy(account::riattiva).isInstanceOf(IllegalStateException.class);
        account.revoca(REVOCA);
        assertThatThrownBy(() -> account.revoca(REVOCA)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Il limite dei dati scaduti resta dopo la riattivazione e non torna mai indietro")
    void limiteDeiDatiScaduti() {
        AccountJpa account = attivo();
        assertThat(account.getDatiScadutiFinoA()).isNull();
        Instant riattivazione = REVOCA.plusSeconds(60);

        account.revoca(REVOCA);
        account.segnaDatiScadutiFinoA(riattivazione);
        account.riattiva();
        assertThat(account.getDatiScadutiFinoA()).isEqualTo(riattivazione);

        account.segnaDatiScadutiFinoA(REVOCA);
        assertThat(account.getDatiScadutiFinoA()).isEqualTo(riattivazione);
        account.segnaDatiScadutiFinoA(riattivazione.plusSeconds(1));
        assertThat(account.getDatiScadutiFinoA()).isEqualTo(riattivazione.plusSeconds(1));
        assertThatThrownBy(() -> account.segnaDatiScadutiFinoA(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Il nuovo indirizzo si salva in minuscolo; quello di un account revocato non cambia")
    void cambiaEmail() {
        AccountJpa account = attivo();
        account.cambiaEmail("  Nuova.Email@PICUS.test ");
        assertThat(account.getEmail()).isEqualTo("nuova.email@picus.test");

        account.revoca(REVOCA);
        assertThatThrownBy(() -> account.cambiaEmail("altra@picus.test")).isInstanceOf(IllegalStateException.class);
        assertThat(account.getEmail()).isEqualTo("nuova.email@picus.test");
    }

    private static AccountJpa attivo() {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("opt@picus.test", "OPT di prova", RuoloUtente.OPT);
        account.attivaConPassword("hash");
        return account;
    }
}
