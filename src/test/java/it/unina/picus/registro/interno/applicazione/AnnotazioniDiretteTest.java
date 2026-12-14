package it.unina.picus.registro.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sulle annotazioni dirette nel registro (story #373, criteri 1, 2 e 8), con il registro
 * sostituito da un mock.
 *
 * Le annotazioni dirette servono ai moduli i cui comandi non passano dal filtro HTTP del registro (per esempio gli
 * strumenti degli assistenti AI): ricevono lo stato HTTP e lo trasformano nell'esito come il filtro. Si verificano
 * la voce scritta, l'esito per classe di stato, la stessa validazione di IP e risorsa della voce e un errore nella
 * scrittura che non deve arrivare a chi annota.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Annotazioni dirette nel registro")
class AnnotazioniDiretteTest {

    private static final Instant ISTANTE = Instant.parse("2026-12-14T09:00:00Z");
    private static final UUID ACCOUNT = UUID.fromString("3c1a9e52-7b4d-4f28-9e61-5a2b0c8d7f14");

    @Mock
    private RegistroOperazioni registro;

    private AnnotazioniDirette annotazioni;

    @BeforeEach
    void crea() {
        annotazioni = new AnnotazioniDirette(registro);
    }

    private VoceRegistro voceScritta() {
        ArgumentCaptor<VoceRegistro> voce = ArgumentCaptor.forClass(VoceRegistro.class);
        verify(registro).registra(voce.capture());
        return voce.getValue();
    }

    @Test
    @DisplayName("Un'annotazione riuscita diventa una voce con istante, operazione, account, ruolo, IP e risorsa")
    void voceCompleta() {
        annotazioni.annota(ISTANTE, "ASSISTENTE_STRUMENTO", 200, ACCOUNT, RuoloUtente.OPT, "203.0.113.7", "42");

        assertThat(voceScritta()).isEqualTo(new VoceRegistro(ISTANTE, "ASSISTENTE_STRUMENTO",
            EsitoOperazione.RIUSCITA, ACCOUNT, RuoloUtente.OPT, "203.0.113.7", "42"));
    }

    @ParameterizedTest(name = "stato {0} -> {1}")
    @CsvSource({"201, RIUSCITA", "403, NEGATA", "429, NEGATA", "400, NON_VALIDA", "409, CONFLITTO", "500, ERRORE"})
    @DisplayName("Lo stato HTTP dà l'esito con le stesse regole del filtro")
    void esitoDalloStato(int stato, EsitoOperazione esito) {
        annotazioni.annota(ISTANTE, "ASSISTENTE_STRUMENTO", stato, ACCOUNT, RuoloUtente.BANCO, "127.0.0.1", null);

        assertThat(voceScritta().esito()).isEqualTo(esito);
    }

    @Test
    @DisplayName("Un collegamento fallito si annota senza account né ruolo")
    void senzaAccount() {
        annotazioni.annota(ISTANTE, "ASSISTENTE_COLLEGATO", 401, null, null, "127.0.0.1", null);

        VoceRegistro voce = voceScritta();
        assertThat(voce.esito()).isEqualTo(EsitoOperazione.NEGATA);
        assertThat(voce.accountId()).isNull();
        assertThat(voce.ruolo()).isNull();
    }

    @Test
    @DisplayName("Un IP o una risorsa che non hanno la forma attesa restano vuoti, come nelle altre voci")
    void validazioneDellaVoce() {
        annotazioni.annota(ISTANTE, "ASSISTENTE_STRUMENTO", 200, ACCOUNT, RuoloUtente.OPT, "mario.rossi@picus.test",
            "token monouso");

        VoceRegistro voce = voceScritta();
        assertThat(voce.indirizzoIp()).isNull();
        assertThat(voce.risorsa()).isNull();
    }

    @Test
    @DisplayName("Un errore nella scrittura non arriva a chi annota: il comando resta com'era")
    void scritturaFallita() {
        doThrow(new IllegalStateException("database non raggiungibile")).when(registro).registra(any());

        assertThatNoException().isThrownBy(() -> annotazioni.annota(ISTANTE, "ASSISTENTE_STRUMENTO", 200, ACCOUNT,
            RuoloUtente.OPT, "127.0.0.1", null));
    }
}
