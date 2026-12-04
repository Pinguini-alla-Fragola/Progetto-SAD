package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;

/** Ogni configurazione del trimestre dice da sé quale versione vale e se accetta invii, senza switch nei servizi. */
@Tag("unit")
@DisplayName("Comportamento della configurazione di un trimestre")
class ConfigurazioneTrimestreTest {

    private static final Trimestre TRIMESTRE = new Trimestre(2025, 1);
    private static final Instant ISTANTE = Instant.parse("2025-01-01T00:00:00Z");
    private static final VersioneCategorie PUBBLICATA = versione(StatoVersioneCategorie.PUBBLICATA, "v1");
    private static final VersioneCategorie STORICA = versione(StatoVersioneCategorie.LEGACY, "v0.1");
    private static final VersioneCategorie PROVVISORIA = versione(StatoVersioneCategorie.LEGACY, "v0.1");

    @Test
    @DisplayName("Una configurazione pubblicata vale per il trimestre e vincola gli invii")
    void pubblicata() {
        var conf = new ConfigurazioneTrimestre.Pubblicata(TRIMESTRE, PUBBLICATA, ISTANTE);

        assertThat(conf.versioneAssegnata()).containsSame(PUBBLICATA);
        assertThat(conf.versionePubblicata()).containsSame(PUBBLICATA);
        assertThat(conf.accettaInvii()).isTrue();
        assertThat(conf.versioneInVigore(() -> PROVVISORIA)).containsSame(PUBBLICATA);
        assertThatCode(() -> conf.richiediInvii("assente")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Un'associazione storica vale per il trimestre ma non è una versione pubblicata")
    void storica() {
        var conf = new ConfigurazioneTrimestre.LegacyProvvisoria(TRIMESTRE, STORICA, ISTANTE);

        assertThat(conf.versioneAssegnata()).containsSame(STORICA);
        assertThat(conf.versionePubblicata()).isEmpty();
        assertThat(conf.accettaInvii()).isTrue();
        assertThat(conf.versioneInVigore(() -> PROVVISORIA)).containsSame(STORICA);
    }

    @Test
    @DisplayName("Prima di ogni pubblicazione un trimestre non configurato usa la versione provvisoria")
    void transitorio() {
        var conf = new ConfigurazioneTrimestre.NonConfigurata(TRIMESTRE, true);

        assertThat(conf.versioneAssegnata()).isEmpty();
        assertThat(conf.versionePubblicata()).isEmpty();
        assertThat(conf.accettaInvii()).isTrue();
        assertThat(conf.versioneInVigore(() -> PROVVISORIA)).containsSame(PROVVISORIA);
        assertThatCode(() -> conf.richiediInvii("assente")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Dopo la prima pubblicazione un trimestre non configurato rifiuta gli invii con il messaggio dato")
    void assente() {
        var conf = new ConfigurazioneTrimestre.NonConfigurata(TRIMESTRE, false);

        assertThat(conf.accettaInvii()).isFalse();
        assertThat(conf.versioneInVigore(() -> {
            throw new AssertionError("la versione provvisoria non serve");
        })).isEmpty();
        assertThatThrownBy(() -> conf.richiediInvii("Configurazione assente per il trimestre"))
                .isInstanceOf(ConfigurazioneTrimestreAssenteException.class)
                .hasMessage("Configurazione assente per il trimestre");
    }

    private static VersioneCategorie versione(StatoVersioneCategorie stato, String codice) {
        return new VersioneCategorie(UUID.randomUUID(), TracciatoMonitoraggio.TM_OP_01, codice, stato,
                "Versione sintetica", ISTANTE, ISTANTE, 0,
                List.of(new VoceCategoriaVersione("MINORI", "Minori", "Definizione sintetica", 0)));
    }
}
