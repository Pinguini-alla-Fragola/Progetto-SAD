package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * STATE-005: l'istante dell'esito appartiene allo stato letto. Un annullamento confermato fra la
 * lettura della pratica e quella dello storico non deve dare alla conferma l'istante dell'annullamento.
 */
@DisplayName("STATE-005 · Istante dell'esito con un annullamento concorrente")
class IstanteEsitoConcorrenteTest extends BlackBoxPostgresTest {

    @MockitoSpyBean
    private RichiestaRepository repository;

    @Autowired
    private PlatformTransactionManager transazioni;

    @Test
    @DisplayName("nella consultazione singola la conferma letta conserva il proprio istante")
    void consultazioneSingola() {
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaConfermata(titolare, scenario.erogatore(TipoErogatore.OPT));
        Instant confermataIl = scenario.istantanea(id).esitoIl();
        var annullaUnaVolta = annullamentoDopoLaLettura(titolare, id);
        doAnswer(invocazione -> {
            Object letta = invocazione.callRealMethod();
            annullaUnaVolta.run();
            return letta;
        }).when(repository).cercaPerId(id);

        RichiestaDettaglio dettaglio = scenario.consultazione().consultaRichiesta(scenario.banco().identita(), id);

        assertThat(dettaglio.richiesta().stato()).isEqualTo(StatoRichiesta.CONFERMATA);
        assertThat(dettaglio.esitoIl()).isEqualTo(confermataIl);
        assertThat(scenario.istantanea(id).richiesta().stato())
                .as("l'annullamento concorrente è stato confermato").isEqualTo(StatoRichiesta.ANNULLATA);
    }

    @Test
    @DisplayName("nell'elenco la conferma letta conserva il proprio istante")
    void elenco() {
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaConfermata(titolare, scenario.erogatore(TipoErogatore.OPT));
        Instant confermataIl = scenario.istantanea(id).esitoIl();
        var annullaUnaVolta = annullamentoDopoLaLettura(titolare, id);
        doAnswer(invocazione -> {
            Object lette = invocazione.callRealMethod();
            annullaUnaVolta.run();
            return lette;
        }).when(repository).cercaPerIds(any());

        List<RichiestaDettaglio> dettagli = scenario.consultazione().consultaRichieste(scenario.banco().identita(),
                List.of(id));

        assertThat(dettagli.getFirst().richiesta().stato()).isEqualTo(StatoRichiesta.CONFERMATA);
        assertThat(dettagli.getFirst().esitoIl()).isEqualTo(confermataIl);
    }

    /** Annulla la pratica in una transazione propria, confermata subito, solo alla prima chiamata. */
    private Runnable annullamentoDopoLaLettura(Account titolare, UUID id) {
        var nuova = new TransactionTemplate(transazioni);
        nuova.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var eseguito = new AtomicBoolean();
        return () -> {
            if (eseguito.compareAndSet(false, true)) {
                nuova.executeWithoutResult(stato -> scenario.annullamento()
                        .annullaRichiesta(titolare.identita(), id, "Motivo sintetico"));
            }
        };
    }
}
