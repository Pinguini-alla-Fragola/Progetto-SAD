package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;

import it.unina.picus.richieste.api.AnnullamentoRevocaErogatoreApi;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * #67: l'annullamento dopo la revoca è registrato nel commit della revoca e ripreso se il primo
 * tentativo fallisce. La ripresa automatica gira una volta all'ora ({@code application.properties} dei test), così la avvia solo
 * il test.
 */
@DisplayName("#67 · Ripresa dell'annullamento dopo la revoca")
class RipresaAnnullamentoRevocaTest extends BlackBoxPostgresTest {

    @MockitoSpyBean
    private AnnullamentoRevocaErogatoreApi annullamento;

    @Autowired
    private AnnullamentoSuRevocaUtenza ripresa;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("dopo un primo tentativo fallito la revoca resta in coda e la ripresa annulla la pratica")
    void ripresaDopoTentativoFallito() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.INTERNO_BANCO);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);
        // Lo stub va sul bersaglio: il proxy transazionale richiederebbe una transazione già aperta.
        AnnullamentoRevocaErogatoreApi bersaglio = AopTestUtils.getUltimateTargetObject(annullamento);
        doThrow(new IllegalStateException("guasto simulato")).doCallRealMethod()
                .when(bersaglio).annullaRichiestePerRevocaErogatore(erogatore.id());

        scenario.amministrazione().revocaUtenzaOperatore(scenario.banco().identita(), erogatore.id());

        assertThat(scenario.istantanea(id).richiesta().stato())
                .as("il primo tentativo non ha annullato la pratica").isEqualTo(StatoRichiesta.IN_PROGRAMMAZIONE);
        assertThat(tentativi(erogatore.id())).as("la revoca resta in coda con un tentativo fallito").isEqualTo(1);
        assertThat(rimandata(erogatore.id())).as("il tentativo successivo è rimandato").isTrue();

        rendiDovuta(erogatore.id());
        ripresa.riprendiDovuti();

        RichiestaDettaglio dopo = scenario.istantanea(id);
        assertThat(dopo.richiesta().stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(dopo.motivoAnnullamento()).isEqualTo(ServizioAnnullamentoRevocaErogatore.MOTIVO_REVOCA_EROGATORE);
        assertThat(righe(erogatore.id())).as("la revoca esce dalla coda con l'annullamento").isEqualTo(0);
    }

    @Test
    @DisplayName("un annullamento riuscito al primo tentativo non lascia la revoca in coda")
    void primoTentativoRiuscito() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);

        scenario.amministrazione().revocaUtenzaOpt(scenario.banco().identita(), erogatore.id());

        assertThat(scenario.istantanea(id).richiesta().stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(righe(erogatore.id())).isEqualTo(0);
    }

    @Test
    @DisplayName("una revoca già elaborata non viene ripresa una seconda volta")
    void elaborazioneRipetuta() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        scenario.richiestaInProgrammazione(titolare, erogatore);
        scenario.amministrazione().revocaUtenzaOpt(scenario.banco().identita(), erogatore.id());

        assertThat(ripresa.elabora(erogatore.id())).as("la riga è già stata tolta").isFalse();
    }

    @Test
    @DisplayName("una revoca precedente all'aggiornamento, messa in coda da V35, viene annullata dalla ripresa")
    void revocaPrecedenteAllAggiornamento() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);
        // Stato lasciato da una revoca fatta prima di V35: account revocato, pratica ancora assegnata.
        jdbc.update("update utenze_account set stato = 'REVOCATO' where id = ?", erogatore.id());
        jdbc.update("insert into richieste_annullamenti_revoca (erogatore_id) values (?)", erogatore.id());

        ripresa.riprendiDovuti();

        RichiestaDettaglio dopo = scenario.istantanea(id);
        assertThat(dopo.richiesta().stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(dopo.motivoAnnullamento()).isEqualTo(ServizioAnnullamentoRevocaErogatore.MOTIVO_REVOCA_EROGATORE);
        assertThat(righe(erogatore.id())).isEqualTo(0);
    }

    private int righe(UUID erogatoreId) {
        return jdbc.queryForObject("select count(*) from richieste_annullamenti_revoca where erogatore_id = ?",
                Integer.class, erogatoreId);
    }

    private int tentativi(UUID erogatoreId) {
        return jdbc.queryForObject("select tentativi from richieste_annullamenti_revoca where erogatore_id = ?",
                Integer.class, erogatoreId);
    }

    private boolean rimandata(UUID erogatoreId) {
        return jdbc.queryForObject("""
                select disponibile_dal > current_timestamp from richieste_annullamenti_revoca
                 where erogatore_id = ?
                """, Boolean.class, erogatoreId);
    }

    private void rendiDovuta(UUID erogatoreId) {
        jdbc.update("""
                update richieste_annullamenti_revoca
                   set disponibile_dal = current_timestamp - interval '1 second' where erogatore_id = ?
                """, erogatoreId);
    }
}
