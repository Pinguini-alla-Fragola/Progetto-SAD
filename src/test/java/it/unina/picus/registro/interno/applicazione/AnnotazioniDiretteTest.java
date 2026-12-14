package it.unina.picus.registro.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #376 sulle annotazioni dirette nel registro (story #373, criteri 1, 2 e 8).
 *
 * Le annotazioni dirette servono ai moduli i cui comandi non passano dal filtro HTTP del registro (per esempio gli
 * strumenti degli assistenti AI): ricevono lo stato HTTP e lo trasformano nell'esito come il filtro. Il registro è un
 * finto che tiene le voci scritte. Si verificano la voce scritta, l'esito calcolato dallo stato, la stessa validazione
 * di IP e risorsa della voce e un errore nella scrittura che non deve arrivare a chi annota. La tabella completa degli
 * stati è in EsitoOperazioneTest e le forme ammesse di IP e risorsa in VoceRegistroTest: qui basta un caso per regola.
 */
@Tag("task-376")
@Tag("unit")
@DisplayName("#376 Annotazioni dirette nel registro")
class AnnotazioniDiretteTest {

    private static final Instant ISTANTE = Instant.parse("2026-12-14T09:00:00Z");
    private static final UUID ACCOUNT = UUID.fromString("3c1a9e52-7b4d-4f28-9e61-5a2b0c8d7f14");
    private static final String STRUMENTO = "ASSISTENTE_STRUMENTO";

    private final List<VoceRegistro> scritte = new ArrayList<>();
    private final AnnotazioniDirette annotazioni = new AnnotazioniDirette(scritte::add);

    private VoceRegistro unicaVoceScritta() {
        assertThat(scritte).hasSize(1);
        return scritte.getFirst();
    }

    @Test
    @DisplayName("Un'annotazione riuscita diventa una voce con istante, operazione, account, ruolo, IP e risorsa")
    void voceCompleta() {
        annotazioni.annota(ISTANTE, STRUMENTO, 200, ACCOUNT, RuoloUtente.OPT, "203.0.113.7", "42");

        assertThat(unicaVoceScritta()).isEqualTo(new VoceRegistro(ISTANTE, STRUMENTO, EsitoOperazione.RIUSCITA,
            ACCOUNT, RuoloUtente.OPT, "203.0.113.7", "42"));
    }

    @Test
    @DisplayName("Lo stato HTTP dà l'esito con le stesse regole del filtro: un conflitto resta un conflitto")
    void esitoDalloStato() {
        annotazioni.annota(ISTANTE, STRUMENTO, 409, ACCOUNT, RuoloUtente.BANCO, "127.0.0.1", null);

        assertThat(unicaVoceScritta().esito()).isEqualTo(EsitoOperazione.CONFLITTO);
    }

    @Test
    @DisplayName("Un collegamento rifiutato si annota come negato, senza account né ruolo")
    void senzaAccount() {
        annotazioni.annota(ISTANTE, "ASSISTENTE_COLLEGATO", 401, null, null, "127.0.0.1", null);

        assertThat(unicaVoceScritta()).extracting(VoceRegistro::esito, VoceRegistro::accountId, VoceRegistro::ruolo)
            .containsExactly(EsitoOperazione.NEGATA, null, null);
    }

    @Test
    @DisplayName("Un IP o una risorsa che non hanno la forma attesa restano vuoti, come nelle altre voci")
    void validazioneDellaVoce() {
        annotazioni.annota(ISTANTE, STRUMENTO, 200, ACCOUNT, RuoloUtente.OPT, "mario.rossi@picus.test",
            "token monouso");

        assertThat(unicaVoceScritta()).extracting(VoceRegistro::indirizzoIp, VoceRegistro::risorsa)
            .containsOnlyNulls();
    }

    @Test
    @DisplayName("Un errore nella scrittura non arriva a chi annota: il comando resta com'era")
    void scritturaFallita() {
        AnnotazioniDirette suRegistroGuasto = new AnnotazioniDirette(voce -> {
            throw new IllegalStateException("database non raggiungibile");
        });

        assertThatNoException().isThrownBy(() -> suRegistroGuasto.annota(ISTANTE, STRUMENTO, 200, ACCOUNT,
            RuoloUtente.OPT, "127.0.0.1", null));
    }
}
