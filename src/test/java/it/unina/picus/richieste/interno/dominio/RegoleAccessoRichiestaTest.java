package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta.Soggetti;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** Unica regola per azione e attore (#28): i servizi non ne tengono copie. */
@Tag("unit")
@DisplayName("Regole di accesso per azione e attore")
class RegoleAccessoRichiestaTest {

    private static final UUID TITOLARE = UUID.randomUUID();
    private static final UUID EROGATORE = UUID.randomUUID();
    private static final Soggetti ASSEGNATA = new Soggetti(TITOLARE, EROGATORE);
    private static final Soggetti NON_ASSEGNATA = new Soggetti(TITOLARE, null);

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final IdentitaAutenticata OPT_TITOLARE = new IdentitaAutenticata(TITOLARE, RuoloUtente.OPT);
    private static final IdentitaAutenticata OPT_ESTRANEA = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
    private static final IdentitaAutenticata OPERATORE_ASSEGNATO =
            new IdentitaAutenticata(EROGATORE, RuoloUtente.OPERATORE);

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = AzioneRichiesta.class, names = "ANNULLA", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("I comandi di coordinamento sono del solo Banco e il ruolo basta a deciderli")
    void coordinamentoRiservatoAlBanco(AzioneRichiesta azione) {
        assertThat(RegoleAccessoRichiesta.consente(azione, BANCO, ASSEGNATA)).isTrue();
        assertThat(RegoleAccessoRichiesta.consente(azione, OPT_TITOLARE, ASSEGNATA)).isFalse();
        assertThat(RegoleAccessoRichiesta.consente(azione, OPERATORE_ASSEGNATO, ASSEGNATA)).isFalse();
        assertThatNoException().isThrownBy(() -> RegoleAccessoRichiesta.richiediRuolo(azione, BANCO));
        assertThatThrownBy(() -> RegoleAccessoRichiesta.richiediRuolo(azione, OPT_TITOLARE))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("Annullano il Banco, la OPT titolare e l'erogatore assegnato")
    void annullamentoAiSoggettiDellaPratica() {
        assertThat(RegoleAccessoRichiesta.consente(AzioneRichiesta.ANNULLA, BANCO, ASSEGNATA)).isTrue();
        assertThat(RegoleAccessoRichiesta.consente(AzioneRichiesta.ANNULLA, OPT_TITOLARE, ASSEGNATA)).isTrue();
        assertThat(RegoleAccessoRichiesta.consente(AzioneRichiesta.ANNULLA, OPERATORE_ASSEGNATO, ASSEGNATA)).isTrue();
        assertThat(RegoleAccessoRichiesta.consente(AzioneRichiesta.ANNULLA, OPT_ESTRANEA, ASSEGNATA)).isFalse();
        assertThat(RegoleAccessoRichiesta.consente(AzioneRichiesta.ANNULLA, OPERATORE_ASSEGNATO, NON_ASSEGNATA))
                .as("prima dell'assegnazione la relazione erogatore non concede nulla").isFalse();
        assertThatThrownBy(() -> RegoleAccessoRichiesta.richiedi(AzioneRichiesta.ANNULLA, OPT_ESTRANEA, ASSEGNATA))
                .isInstanceOf(SecurityException.class);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(AzioneRichiesta.class)
    @DisplayName("Un'identità incompleta non può nulla")
    void identitaIncompleta(AzioneRichiesta azione) {
        assertThat(RegoleAccessoRichiesta.consente(azione, null, ASSEGNATA)).isFalse();
        assertThat(RegoleAccessoRichiesta.consente(azione, new IdentitaAutenticata(null, RuoloUtente.BANCO), ASSEGNATA))
                .isFalse();
        assertThat(RegoleAccessoRichiesta.consente(azione, new IdentitaAutenticata(TITOLARE, null), ASSEGNATA))
                .isFalse();
        assertThatThrownBy(() -> RegoleAccessoRichiesta.richiediRuolo(azione, null))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("Il contatto si consulta solo dal suo destinatario")
    void destinatarioDelContatto() {
        assertThatNoException().isThrownBy(
                () -> RegoleAccessoRichiesta.verificaDestinatarioContatto(OPERATORE_ASSEGNATO, EROGATORE));
        assertThatThrownBy(() -> RegoleAccessoRichiesta.verificaDestinatarioContatto(OPT_ESTRANEA, EROGATORE))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> RegoleAccessoRichiesta.verificaDestinatarioContatto(null, EROGATORE))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("Consultano il Banco, la OPT titolare e l'erogatore assegnato; i dati del titolare no all'erogatore")
    void consultazioneEDatiDelTitolare() {
        assertThat(RegoleAccessoRichiesta.puoConsultare(OPERATORE_ASSEGNATO, ASSEGNATA)).isTrue();
        assertThat(RegoleAccessoRichiesta.puoConsultare(OPT_ESTRANEA, ASSEGNATA)).isFalse();
        assertThat(RegoleAccessoRichiesta.vedeDatiDelTitolare(BANCO, ASSEGNATA)).isTrue();
        assertThat(RegoleAccessoRichiesta.vedeDatiDelTitolare(OPT_TITOLARE, ASSEGNATA)).isTrue();
        assertThat(RegoleAccessoRichiesta.vedeDatiDelTitolare(OPERATORE_ASSEGNATO, ASSEGNATA)).isFalse();
    }
}
