package it.unina.picus.richieste.interno.applicazione;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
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
 * tentativo fallisce. La ripresa automatica è rimandata di un'ora, così la avvia solo il test.
 */
@TestPropertySource(properties = "picus.richieste.ripresa-annullamenti-revoca=PT1H")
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

        assertEquals(StatoRichiesta.IN_PROGRAMMAZIONE, scenario.istantanea(id).richiesta().stato(),
                "il primo tentativo non ha annullato la pratica");
        assertEquals(1, tentativi(erogatore.id()), "la revoca resta in coda con un tentativo fallito");
        assertTrue(rimandata(erogatore.id()), "il tentativo successivo è rimandato");

        rendiDovuta(erogatore.id());
        ripresa.riprendiDovuti();

        RichiestaDettaglio dopo = scenario.istantanea(id);
        assertEquals(StatoRichiesta.ANNULLATA, dopo.richiesta().stato());
        assertEquals(ServizioAnnullamentoRevocaErogatore.MOTIVO_REVOCA_EROGATORE, dopo.motivoAnnullamento());
        assertEquals(0, righe(erogatore.id()), "la revoca esce dalla coda con l'annullamento");
    }

    @Test
    @DisplayName("un annullamento riuscito al primo tentativo non lascia la revoca in coda")
    void primoTentativoRiuscito() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);

        scenario.amministrazione().revocaUtenzaOpt(scenario.banco().identita(), erogatore.id());

        assertEquals(StatoRichiesta.ANNULLATA, scenario.istantanea(id).richiesta().stato());
        assertEquals(0, righe(erogatore.id()));
    }

    @Test
    @DisplayName("una revoca già elaborata non viene ripresa una seconda volta")
    void elaborazioneRipetuta() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        scenario.richiestaInProgrammazione(titolare, erogatore);
        scenario.amministrazione().revocaUtenzaOpt(scenario.banco().identita(), erogatore.id());

        assertFalse(ripresa.elabora(erogatore.id()), "la riga è già stata tolta");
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
        assertEquals(StatoRichiesta.ANNULLATA, dopo.richiesta().stato());
        assertEquals(ServizioAnnullamentoRevocaErogatore.MOTIVO_REVOCA_EROGATORE, dopo.motivoAnnullamento());
        assertEquals(0, righe(erogatore.id()));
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
