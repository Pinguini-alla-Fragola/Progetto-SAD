package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * #363-#366 · Chi compila, chi legge e chi rettifica una scheda trimestrale. L'identità incompleta non ha mai accesso,
 * il Banco legge ma non compila, e una scheda la rettifica solo chi l'ha inviata.
 */
@Tag("unit")
@DisplayName("Regole di accesso alle schede trimestrali")
class RegoleAccessoMonitoraggioTest {

    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID ALTRO = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(ACCOUNT, RuoloUtente.BANCO);
    private static final IdentitaAutenticata OPERATORE = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPERATORE);
    private static final IdentitaAutenticata OPT = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT);
    private static final IdentitaAutenticata[] INCOMPLETE = {
        new IdentitaAutenticata(null, RuoloUtente.OPERATORE), new IdentitaAutenticata(ACCOUNT, null), null};

    @Test
    @DisplayName("Operatori e OPT compilano ciascuno il proprio tipo di scheda; il Banco no")
    void compilatore() {
        assertThat(RegoleAccessoMonitoraggio.verificaCompilatore(OPERATORE)).isEqualTo(TipoScheda.OPERATORE);
        assertThat(RegoleAccessoMonitoraggio.verificaCompilatore(OPT)).isEqualTo(TipoScheda.OPT);
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaCompilatore(BANCO))
                .isInstanceOf(SecurityException.class).hasMessage("Operazione riservata a operatori e OPT");
        for (IdentitaAutenticata attore : INCOMPLETE) {
            assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaCompilatore(attore))
                    .isInstanceOf(SecurityException.class);
        }
    }

    @Test
    @DisplayName("Riepilogo, download del trimestre e regole delle rettifiche sono riservati al Banco")
    void banco() {
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaBanco(BANCO)).doesNotThrowAnyException();
        for (IdentitaAutenticata attore : new IdentitaAutenticata[] {OPERATORE, OPT,
                new IdentitaAutenticata(null, RuoloUtente.BANCO), null}) {
            assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaBanco(attore))
                    .isInstanceOf(SecurityException.class).hasMessage("Operazione riservata al Banco");
        }
    }

    @Test
    @DisplayName("Una scheda la leggono il Banco e il titolare; un altro account no, anche se la scheda non esiste")
    void consultazione() {
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaConsultazione(BANCO, ALTRO)).doesNotThrowAnyException();
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaConsultazione(BANCO, null)).doesNotThrowAnyException();
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaConsultazione(OPERATORE, ACCOUNT))
                .doesNotThrowAnyException();
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaConsultazione(OPT, ACCOUNT)).doesNotThrowAnyException();
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaConsultazione(OPT, ALTRO))
                .isInstanceOf(SecurityException.class).hasMessage("Accesso negato alla scheda");
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaConsultazione(OPERATORE, null))
                .isInstanceOf(SecurityException.class);
        for (IdentitaAutenticata attore : INCOMPLETE) {
            assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaConsultazione(attore, ACCOUNT))
                    .isInstanceOf(SecurityException.class);
        }
    }

    @Test
    @DisplayName("Rettifica solo il titolare: il Banco no, e una scheda inesistente dà lo stesso rifiuto")
    void rettifica() {
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaRettifica(OPERATORE, ACCOUNT)).doesNotThrowAnyException();
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaRettifica(OPT, ACCOUNT)).doesNotThrowAnyException();
        for (UUID autore : new UUID[] {ALTRO, null}) {
            assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaRettifica(OPERATORE, autore))
                    .isInstanceOf(SecurityException.class)
                    .hasMessage("Solo chi ha inviato la scheda può rettificarla");
        }
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaRettifica(BANCO, ACCOUNT))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaRettifica(null, ACCOUNT))
                .isInstanceOf(SecurityException.class);
    }
}
