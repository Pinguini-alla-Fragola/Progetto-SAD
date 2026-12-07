package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.AzioneTrattativa;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.StatoProposta;

/** Regole dello scambio di proposte (#398, #401), senza database: ordine, risposte e azioni consentite. */
@Tag("unit")
@Tag("issue-401")
@DisplayName("Scambio di proposte di appuntamento")
class TrattativaAppuntamentoTest {

    private static final UUID RICHIESTA = UUID.randomUUID();
    private static final UUID BANCO = UUID.randomUUID();
    private static final UUID EROGATORE = UUID.randomUUID();
    private static final Instant ORA = Instant.parse("2030-03-01T08:00:00Z");
    private static final PropostaAppuntamento.Dati IN_SEDE = new PropostaAppuntamento.Dati(Modalita.IN_PRESENZA,
            Instant.parse("2030-03-14T09:30:00Z"), "Sede di via Roma 1", null);

    private final List<PropostaAppuntamento> registrate = new ArrayList<>();

    /** Trattativa con le proposte registrate finora, come la ricostruisce il servizio a ogni comando. */
    private TrattativaAppuntamento trattativa() {
        return new TrattativaAppuntamento(RICHIESTA, List.copyOf(registrate));
    }

    /** Registra la nuova proposta e marca come superata quella che sostituisce, come il repository. */
    private PropostaAppuntamento registra(PropostaAppuntamento nuova) {
        registrate.replaceAll(proposta -> proposta.corrente() ? superata(proposta) : proposta);
        registrate.add(nuova);
        return nuova;
    }

    private static PropostaAppuntamento superata(PropostaAppuntamento proposta) {
        return new PropostaAppuntamento(proposta.richiestaId(), proposta.numero(), proposta.autore(),
                proposta.autoreId(), proposta.dati(), proposta.propostaIl(), proposta.accettataIl(),
                proposta.accettataDa(), ORA);
    }

    private PropostaAppuntamento proponi(Parte parte, Integer inRispostaA) {
        return registra(trattativa().proponi(parte, parte == Parte.BANCO ? BANCO : EROGATORE, inRispostaA, IN_SEDE, ORA));
    }

    @Test
    @DisplayName("La prima proposta spetta al Banco e porta il numero 1; prima di essa l'erogatore non ha azioni")
    void primaProposta() {
        assertThat(trattativa().corrente()).isEmpty();
        assertThat(trattativa().azioni(Parte.BANCO, true)).containsExactly(AzioneTrattativa.PROPONI);
        assertThat(trattativa().azioni(Parte.EROGATORE, true)).isEmpty();
        assertThatThrownBy(() -> trattativa().proponi(Parte.EROGATORE, EROGATORE, null, IN_SEDE, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La prima proposta spetta al Banco");

        PropostaAppuntamento prima = proponi(Parte.BANCO, null);

        assertThat(prima.numero()).isEqualTo(1);
        assertThat(prima.stato()).isEqualTo(StatoProposta.IN_ATTESA);
        assertThat(prima.propostaIl()).isEqualTo(ORA);
        assertThat(trattativa().corrente()).contains(prima);
    }

    @Test
    @DisplayName("La controproposta sostituisce quella corrente; chi risponde a una proposta già cambiata riceve un conflitto")
    void controproposta() {
        proponi(Parte.BANCO, null);
        PropostaAppuntamento contro = proponi(Parte.EROGATORE, 1);

        assertThat(contro.numero()).isEqualTo(2);
        assertThat(trattativa().dallaPiuRecente()).extracting(PropostaAppuntamento::numero).containsExactly(2, 1);
        assertThat(trattativa().dallaPiuRecente()).extracting(PropostaAppuntamento::stato)
                .containsExactly(StatoProposta.IN_ATTESA, StatoProposta.SUPERATA);
        // Il Banco aveva ancora davanti la proposta 1: la sua nuova proposta non sovrascrive quella dell'erogatore.
        assertThatThrownBy(() -> trattativa().proponi(Parte.BANCO, BANCO, 1, IN_SEDE, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La proposta corrente è cambiata");
        assertThatThrownBy(() -> trattativa().proponi(Parte.BANCO, BANCO, null, IN_SEDE, ORA))
                .isInstanceOf(ConflittoRichiestaException.class);
    }

    @Test
    @DisplayName("L'assenso è dell'altra parte, vale solo per la proposta corrente e ripetuto non cambia nulla")
    void assenso() {
        proponi(Parte.BANCO, null);

        assertThatThrownBy(() -> trattativa().assenti(Parte.BANCO, BANCO, 1, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("L'assenso spetta all'altra parte");
        assertThatThrownBy(() -> trattativa().assenti(Parte.EROGATORE, EROGATORE, 2, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La proposta non è più quella corrente");

        PropostaAppuntamento accettata = trattativa().assenti(Parte.EROGATORE, EROGATORE, 1, ORA).orElseThrow();
        assertThat(accettata.stato()).isEqualTo(StatoProposta.ACCETTATA);
        assertThat(accettata.accettataDa()).isEqualTo(EROGATORE);
        registrate.set(0, accettata);

        assertThat(trattativa().assenti(Parte.EROGATORE, EROGATORE, 1, ORA.plusSeconds(60))).isEmpty();
        assertThat(trattativa().azioni(Parte.EROGATORE, true)).containsExactly(AzioneTrattativa.PROPONI);
        assertThat(trattativa().azioni(Parte.BANCO, true)).containsExactly(AzioneTrattativa.PROPONI);
    }

    @Test
    @DisplayName("Una proposta superata non si può più accettare, anche se era stata accettata")
    void superataNonAccettabile() {
        proponi(Parte.BANCO, null);
        registrate.set(0, trattativa().assenti(Parte.EROGATORE, EROGATORE, 1, ORA).orElseThrow());
        proponi(Parte.BANCO, 1);

        assertThat(trattativa().dallaPiuRecente().getLast().stato()).isEqualTo(StatoProposta.SUPERATA);
        assertThatThrownBy(() -> trattativa().assenti(Parte.EROGATORE, EROGATORE, 1, ORA))
                .isInstanceOf(ConflittoRichiestaException.class);
        assertThat(trattativa().azioni(Parte.EROGATORE, true))
                .containsExactlyInAnyOrder(AzioneTrattativa.PROPONI, AzioneTrattativa.ASSENTI);
    }

    @Test
    @DisplayName("Con lo scambio chiuso nessuna parte ha azioni")
    void scambioChiuso() {
        proponi(Parte.BANCO, null);
        assertThat(trattativa().azioni(Parte.BANCO, false)).isEmpty();
        assertThat(trattativa().azioni(Parte.EROGATORE, false)).isEmpty();
    }

    @Test
    @DisplayName("Le proposte arrivano in qualsiasi ordine e la numerazione prosegue dall'ultima")
    void ordine() {
        proponi(Parte.BANCO, null);
        proponi(Parte.EROGATORE, 1);
        PropostaAppuntamento terza = trattativa().proponi(Parte.BANCO, BANCO, 2, IN_SEDE, ORA);
        TrattativaAppuntamento rovesciata = new TrattativaAppuntamento(RICHIESTA, registrate.reversed());

        assertThat(terza.numero()).isEqualTo(3);
        assertThat(rovesciata.dallaPiuRecente()).extracting(PropostaAppuntamento::numero).containsExactly(2, 1);
        assertThat(rovesciata.corrente()).map(PropostaAppuntamento::numero).contains(2);
    }

    @Test
    @DisplayName("Una proposta è coerente: numero da 1, assenso completo, luogo solo in presenza")
    void invarianti() {
        assertThatThrownBy(() -> PropostaAppuntamento.nuova(RICHIESTA, 0, Parte.BANCO, BANCO, IN_SEDE, ORA))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PropostaAppuntamento(RICHIESTA, 1, Parte.BANCO, BANCO, IN_SEDE, ORA, ORA, null,
                null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PropostaAppuntamento.Dati(Modalita.A_DISTANZA, ORA, "Sede", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PropostaAppuntamento.Dati(Modalita.IN_PRESENZA, ORA, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
