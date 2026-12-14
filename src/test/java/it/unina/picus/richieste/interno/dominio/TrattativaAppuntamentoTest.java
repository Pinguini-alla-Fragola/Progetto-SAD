package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.AzioneTrattativa;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.StatoProposta;

/** Regole dello scambio di proposte (#398, #401), senza database: ordine, risposte e azioni consentite. */
@Tag("issue-401")
@Tag("unit")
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

    private PropostaAppuntamento proponi(Parte parte, int revisioneVista) {
        return registra(trattativa().proponi(parte, parte == Parte.BANCO ? BANCO : EROGATORE, revisioneVista, IN_SEDE,
                ORA));
    }

    private void assente(Parte parte, int numero) {
        PropostaAppuntamento accettata = trattativa().assenti(parte, parte == Parte.BANCO ? BANCO : EROGATORE, numero,
                ORA).orElseThrow();
        registrate.replaceAll(proposta -> proposta.numero() == numero ? accettata : proposta);
    }

    @Test
    @DisplayName("La prima proposta spetta al Banco e porta il numero 1; prima di essa l'erogatore non ha azioni")
    void primaProposta() {
        assertThat(trattativa().corrente()).isEmpty();
        assertThat(trattativa().revisione()).isZero();
        assertThat(trattativa().azioni(Parte.BANCO, true)).containsExactly(AzioneTrattativa.PROPONI);
        assertThat(trattativa().azioni(Parte.EROGATORE, true)).isEmpty();
        assertThatThrownBy(() -> trattativa().proponi(Parte.EROGATORE, EROGATORE, 0, IN_SEDE, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La prima proposta spetta al Banco");

        PropostaAppuntamento prima = proponi(Parte.BANCO, 0);

        assertThat(prima)
                .extracting(PropostaAppuntamento::numero, PropostaAppuntamento::stato, PropostaAppuntamento::propostaIl)
                .containsExactly(1, StatoProposta.IN_ATTESA, ORA);
        assertThat(trattativa().corrente()).contains(prima);
        assertThat(trattativa().revisione()).isEqualTo(1);
    }

    @Test
    @DisplayName("La controproposta sostituisce quella corrente; "
            + "chi risponde a una proposta già cambiata riceve un conflitto")
    void controproposta() {
        proponi(Parte.BANCO, 0);
        PropostaAppuntamento contro = proponi(Parte.EROGATORE, 1);

        assertThat(contro.numero()).isEqualTo(2);
        assertThat(trattativa().dallaPiuRecente())
                .extracting(PropostaAppuntamento::numero, PropostaAppuntamento::stato)
                .containsExactly(tuple(2, StatoProposta.IN_ATTESA), tuple(1, StatoProposta.SUPERATA));
        // Il Banco aveva ancora davanti la proposta 1: la sua nuova proposta non sovrascrive quella dell'erogatore.
        assertThatThrownBy(() -> trattativa().proponi(Parte.BANCO, BANCO, 1, IN_SEDE, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("Lo scambio è cambiato dopo la lettura");
        assertThatThrownBy(() -> trattativa().proponi(Parte.BANCO, BANCO, 0, IN_SEDE, ORA))
                .as("revisione ancora più vecchia").isInstanceOf(ConflittoRichiestaException.class);
        assertThat(trattativa().revisione()).as("i conflitti non cambiano la revisione").isEqualTo(3);
    }

    @Test
    @DisplayName("Il controllo preliminare dà gli stessi conflitti della proposta, senza registrare nulla")
    void verificaPreliminare() {
        assertThatThrownBy(() -> trattativa().verificaProposta(Parte.EROGATORE, 0))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La prima proposta spetta al Banco");
        assertThatCode(() -> trattativa().verificaProposta(Parte.BANCO, 0)).doesNotThrowAnyException();

        proponi(Parte.BANCO, 0);
        proponi(Parte.EROGATORE, 1);

        assertThatThrownBy(() -> trattativa().verificaProposta(Parte.BANCO, 1))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("Lo scambio è cambiato dopo la lettura");
        assertThatCode(() -> trattativa().verificaProposta(Parte.BANCO, 3)).doesNotThrowAnyException();
        assertThat(trattativa().revisione()).isEqualTo(3);
    }

    @Test
    @DisplayName("Chi non ha visto l'assenso riceve un conflitto: dopo la rilettura può proporre nuovi dettagli")
    void controPropostaDopoAssenso() {
        proponi(Parte.BANCO, 0);
        assente(Parte.EROGATORE, 1);

        // Due viste avevano letto la proposta 1 ancora in attesa: nessuna delle due sostituisce l'accordo accettato.
        assertThat(trattativa().revisione()).isEqualTo(2);
        assertThatThrownBy(() -> trattativa().proponi(Parte.BANCO, BANCO, 1, IN_SEDE, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("Lo scambio è cambiato dopo la lettura");
        assertThatThrownBy(() -> trattativa().proponi(Parte.EROGATORE, EROGATORE, 1, IN_SEDE, ORA))
                .isInstanceOf(ConflittoRichiestaException.class);
        assertThat(trattativa().corrente()).map(PropostaAppuntamento::stato).contains(StatoProposta.ACCETTATA);

        PropostaAppuntamento nuova = proponi(Parte.EROGATORE, 2);

        assertThat(nuova.numero()).isEqualTo(2);
        assertThat(trattativa().dallaPiuRecente()).extracting(PropostaAppuntamento::stato)
                .containsExactly(StatoProposta.IN_ATTESA, StatoProposta.SUPERATA);
        assertThat(trattativa().revisione()).isEqualTo(3);
    }

    @Test
    @DisplayName("L'assenso è dell'altra parte, vale solo per la proposta corrente e ripetuto non cambia nulla")
    void assenso() {
        proponi(Parte.BANCO, 0);

        assertThatThrownBy(() -> trattativa().assenti(Parte.BANCO, BANCO, 1, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("L'assenso spetta all'altra parte");
        assertThatThrownBy(() -> trattativa().assenti(Parte.EROGATORE, EROGATORE, 2, ORA))
                .isInstanceOf(ConflittoRichiestaException.class)
                .hasMessage("La proposta non è più quella corrente");

        PropostaAppuntamento accettata = trattativa().assenti(Parte.EROGATORE, EROGATORE, 1, ORA).orElseThrow();
        assertThat(accettata).extracting(PropostaAppuntamento::stato, PropostaAppuntamento::accettataDa)
                .containsExactly(StatoProposta.ACCETTATA, EROGATORE);
        registrate.set(0, accettata);

        assertThat(trattativa().assenti(Parte.EROGATORE, EROGATORE, 1, ORA.plusSeconds(60)))
                .as("l'assenso ripetuto non cambia nulla").isEmpty();
        assertThat(trattativa().azioni(Parte.EROGATORE, true)).containsExactly(AzioneTrattativa.PROPONI);
        assertThat(trattativa().azioni(Parte.BANCO, true)).containsExactly(AzioneTrattativa.PROPONI);
    }

    @Test
    @DisplayName("Una proposta superata non si può più accettare, anche se era stata accettata")
    void superataNonAccettabile() {
        proponi(Parte.BANCO, 0);
        assente(Parte.EROGATORE, 1);
        proponi(Parte.BANCO, 2);

        assertThat(trattativa().dallaPiuRecente().getLast().stato()).isEqualTo(StatoProposta.SUPERATA);
        assertThatThrownBy(() -> trattativa().assenti(Parte.EROGATORE, EROGATORE, 1, ORA))
                .isInstanceOf(ConflittoRichiestaException.class);
        assertThat(trattativa().azioni(Parte.EROGATORE, true))
                .containsExactlyInAnyOrder(AzioneTrattativa.PROPONI, AzioneTrattativa.ASSENTI);
    }

    @Test
    @DisplayName("Con lo scambio chiuso nessuna parte ha azioni")
    void scambioChiuso() {
        proponi(Parte.BANCO, 0);
        assertThat(trattativa().azioni(Parte.BANCO, false)).isEmpty();
        assertThat(trattativa().azioni(Parte.EROGATORE, false)).isEmpty();
    }

    @Test
    @DisplayName("Le proposte arrivano in qualsiasi ordine e la numerazione prosegue dall'ultima")
    void ordine() {
        proponi(Parte.BANCO, 0);
        proponi(Parte.EROGATORE, 1);
        PropostaAppuntamento terza = trattativa().proponi(Parte.BANCO, BANCO, 3, IN_SEDE, ORA);
        TrattativaAppuntamento rovesciata = new TrattativaAppuntamento(RICHIESTA, registrate.reversed());

        assertThat(terza.numero()).isEqualTo(3);
        assertThat(rovesciata.dallaPiuRecente()).extracting(PropostaAppuntamento::numero).containsExactly(2, 1);
        assertThat(rovesciata.corrente()).map(PropostaAppuntamento::numero).contains(2);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("proposteIncoerenti")
    @DisplayName("Una proposta è coerente: numero da 1, assenso completo, luogo solo in presenza")
    void invarianti(String caso, ThrowingCallable costruzione) {
        assertThatThrownBy(costruzione).isInstanceOf(IllegalArgumentException.class);
    }

    static Stream<Arguments> proposteIncoerenti() {
        return Stream.of(
                Arguments.of("numero 0", (ThrowingCallable) () ->
                        PropostaAppuntamento.nuova(RICHIESTA, 0, Parte.BANCO, BANCO, IN_SEDE, ORA)),
                Arguments.of("assenso senza autore", (ThrowingCallable) () ->
                        new PropostaAppuntamento(RICHIESTA, 1, Parte.BANCO, BANCO, IN_SEDE, ORA, ORA, null, null)),
                Arguments.of("luogo a distanza", (ThrowingCallable) () ->
                        new PropostaAppuntamento.Dati(Modalita.A_DISTANZA, ORA, "Sede", null)),
                Arguments.of("in presenza senza luogo", (ThrowingCallable) () ->
                        new PropostaAppuntamento.Dati(Modalita.IN_PRESENZA, ORA, null, null)));
    }
}
