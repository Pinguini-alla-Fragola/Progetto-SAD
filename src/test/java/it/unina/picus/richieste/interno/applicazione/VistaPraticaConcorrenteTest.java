package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;

/**
 * La pagina della pratica legge stato, azioni e contatti dalla stessa fotografia del database: un annullamento
 * confermato fra la lettura della pratica e quella dei contatti non deve comparire solo in una parte della pagina.
 */
@DisplayName("Vista della pratica con un annullamento concorrente")
class VistaPraticaConcorrenteTest extends BlackBoxPostgresTest {

    @MockitoSpyBean
    private RichiestaRepository repository;

    @Autowired
    private PlatformTransactionManager transazioni;

    @Autowired
    private ServizioVistaPratica viste;

    @Test
    @DisplayName("stato, azioni e contatti sono tutti precedenti all'annullamento confermato durante la lettura")
    void statoAzioniEContattiDallaStessaFotografia() {
        Account titolare = scenario.optRichiedente();
        var contatto = scenario.contattoInAttesa(titolare, scenario.optRichiedente());
        UUID id = contatto.richiestaId();
        var annullaUnaVolta = annullamentoDopoLaLettura(titolare, id);
        doAnswer(invocazione -> {
            Object letta = invocazione.callRealMethod();
            annullaUnaVolta.run();
            return letta;
        }).when(repository).cercaPerId(id);

        var vista = viste.vista(scenario.banco().identita(), id);

        assertThat(vista.dettaglio().richiesta().stato()).isEqualTo(StatoRichiesta.PRESA_IN_CARICO);
        assertThat(vista.azioni()).contains(AzioneRichiesta.ANNULLA);
        assertThat(vista.contatti()).extracting(ContattoDisponibilita::esito).containsExactly(EsitoContatto.IN_ATTESA);

        var dopo = viste.vista(scenario.banco().identita(), id);
        assertThat(dopo.dettaglio().richiesta().stato()).as("l'annullamento concorrente è stato confermato")
                .isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(dopo.contatti()).extracting(ContattoDisponibilita::esito).containsExactly(EsitoContatto.RITIRATO);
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
