package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** Una sola definizione dei controlli di identità e ruolo, condivisa da schede e conteggi. */
@Tag("unit")
@DisplayName("Regole di accesso comuni del monitoraggio")
class RegoleAccessoMonitoraggioTest {

    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    @Test
    @DisplayName("La configurazione di entrambi i tracciati è riservata al Banco con identità completa")
    void gestioneConfigurazione() {
        assertThatCode(() -> RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(
                new IdentitaAutenticata(ACCOUNT, RuoloUtente.BANCO))).doesNotThrowAnyException();
        for (var attore : new IdentitaAutenticata[] {
                new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT),
                new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPERATORE),
                new IdentitaAutenticata(null, RuoloUtente.BANCO),
                new IdentitaAutenticata(ACCOUNT, null),
                null}) {
            assertThatThrownBy(() -> RegoleAccessoMonitoraggio.verificaGestioneConfigurazione(attore))
                    .isInstanceOf(SecurityException.class).hasMessage("Operazione riservata al Banco");
        }
    }

    @Test
    @DisplayName("Il titolare è lo stesso account con lo stesso ruolo; senza titolare nessuno lo è")
    void titolare() {
        var opt = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT);

        assertThatCode(() -> RegoleAccessoConteggi.verificaConsultazione(opt, ACCOUNT)).doesNotThrowAnyException();
        assertThatThrownBy(() -> RegoleAccessoConteggi.verificaConsultazione(opt, null))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> RegoleAccessoScheda.verificaConsultazione(
                new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT), ACCOUNT)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> RegoleAccessoScheda.verificaConsultazione(
                new IdentitaAutenticata(null, RuoloUtente.OPERATORE), null)).isInstanceOf(SecurityException.class);
    }
}
