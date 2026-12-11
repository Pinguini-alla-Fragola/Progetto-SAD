package it.unina.picus.utenze.interno.persistenza;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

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
    private static final Instant RIATTIVAZIONE = REVOCA.plusSeconds(60);

    @Test
    @DisplayName("La revoca registra quando è avvenuta")
    void revocaRegistraIlMomento() {
        AccountJpa account = attivo();

        account.revoca(REVOCA);

        assertThat(account.getRevocatoIl()).isEqualTo(REVOCA);
    }

    @Test
    @DisplayName("La riattivazione cancella la revoca e cambia la versione delle credenziali")
    void riattivaUnAccountAttivo() {
        AccountJpa account = attivo();
        long versione = account.getVersioneCredenziali();
        account.revoca(REVOCA);

        assertThat(account.riattiva()).isEqualTo(StatoUtenza.ATTIVO);
        assertSoftly(s -> {
            s.assertThat(account.isAttivo()).as("attivo").isTrue();
            s.assertThat(account.getRevocatoIl()).as("data di revoca").isNull();
            s.assertThat(account.getVersioneCredenziali()).as("versione delle credenziali").isGreaterThan(versione);
        });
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
    @DisplayName("Si riattiva solo un account revocato")
    void riattivaSoloUnRevocato() {
        AccountJpa account = attivo();

        assertThatThrownBy(account::riattiva).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Si revoca una volta sola")
    void revocaUnaVoltaSola() {
        AccountJpa account = attivo();
        account.revoca(REVOCA);

        assertThatThrownBy(() -> account.revoca(REVOCA)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Il limite dei dati scaduti non c'è finché non si segna e resta dopo la riattivazione")
    void limiteDeiDatiScadutiDopoLaRiattivazione() {
        AccountJpa account = attivo();
        assertThat(account.getDatiScadutiFinoA()).as("account mai revocato").isNull();

        account.revoca(REVOCA);
        account.segnaDatiScadutiFinoA(RIATTIVAZIONE);
        account.riattiva();

        assertThat(account.getDatiScadutiFinoA()).isEqualTo(RIATTIVAZIONE);
    }

    @Test
    @DisplayName("Il limite dei dati scaduti non torna mai indietro, ma va avanti")
    void limiteDeiDatiScadutiSoloInAvanti() {
        AccountJpa account = attivo();
        account.segnaDatiScadutiFinoA(RIATTIVAZIONE);

        account.segnaDatiScadutiFinoA(REVOCA);
        assertThat(account.getDatiScadutiFinoA()).as("un limite precedente non conta").isEqualTo(RIATTIVAZIONE);

        account.segnaDatiScadutiFinoA(RIATTIVAZIONE.plusSeconds(1));
        assertThat(account.getDatiScadutiFinoA()).as("un limite successivo sostituisce il precedente")
                .isEqualTo(RIATTIVAZIONE.plusSeconds(1));
    }

    @Test
    @DisplayName("Il limite dei dati scaduti è obbligatorio")
    void limiteDeiDatiScadutiObbligatorio() {
        AccountJpa account = attivo();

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
        assertThat(account.getEmail()).as("dopo la revoca").isEqualTo("nuova.email@picus.test");
    }

    private static AccountJpa attivo() {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("opt@picus.test", "OPT di prova", RuoloUtente.OPT);
        account.attivaConPassword("hash");
        return account;
    }
}
