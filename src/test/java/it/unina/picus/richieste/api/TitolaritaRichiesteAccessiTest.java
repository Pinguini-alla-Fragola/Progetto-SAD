package it.unina.picus.richieste.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.monitoraggio.api.MonitoraggioApi;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.shared.AccessiBlackBoxTest;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import it.unina.picus.richieste.api.InvioRichiesteApi.RicercaRichieste;
import it.unina.picus.shared.Paginazione;

/**
 * #28 — CA-01 (OPT titolare e OPT estranea) e CA-09 (identità e permessi ricavati dal server).
 *
 * <p>Tecniche: classi di equivalenza titolare/estranea sulla stessa risorsa (richiesta, elenco,
 * offerta, conteggi), accesso diretto con identificativo altrui e controllo positivo per la titolare.</p>
 */
@DisplayName("#28 CA-01/CA-09 · Titolarità delle richieste e dati della OPT")
class TitolaritaRichiesteAccessiTest extends AccessiBlackBoxTest {

    /** Le richieste più recenti, in una pagina ampia: quella appena creata è sempre tra queste. */
    private static final RicercaRichieste PIU_RECENTI =
            new RicercaRichieste("", null, true, new Paginazione(0, Paginazione.DIMENSIONE_MASSIMA));

    @Test
    @DisplayName("CA-01 · la OPT titolare consulta la propria richiesta")
    void titolareConsultaLaPropriaRichiesta() {
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);

        RichiestaDettaglio dettaglio = scenario.invio().consultaRichiesta(titolare.identita(), id);

        assertEquals(id, dettaglio.richiesta().id());
        assertEquals(titolare.id(), dettaglio.titolareId());
        assertEquals(StatoRichiesta.CREATA, dettaglio.richiesta().stato());
        assertEquals(ScenarioAccessi.DESCRIZIONE, dettaglio.description(), "la descrizione è visibile al titolare");
    }

    @Test
    @DisplayName("CA-01 · la OPT estranea che usa l'identificativo altrui riceve FORBIDDEN senza dati")
    void optEstraneaRiceveForbiddenSullaRichiestaAltrui() {
        Account titolare = scenario.optRichiedente();
        Account estranea = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);

        assertNegatoSenzaModifiche(id, () -> scenario.invio().consultaRichiesta(estranea.identita(), id));
        // stessa risorsa, account titolare: resta consultabile
        assertEquals(id, scenario.invio().consultaRichiesta(titolare.identita(), id).richiesta().id());
    }

    @Test
    @DisplayName("CA-01 · la richiesta compare solo nell'elenco della OPT titolare")
    void richiestaSoloNellElencoDelTitolare() {
        Account titolare = scenario.optRichiedente();
        Account estranea = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);

        assertTrue(scenario.invio().elencoRichiesteOpt(titolare.identita(), PIU_RECENTI).elementi().stream()
                .map(RichiestaSintesi::id).anyMatch(id::equals));
        assertFalse(scenario.invio().elencoRichiesteOpt(estranea.identita(), PIU_RECENTI).elementi().stream()
                .map(RichiestaSintesi::id).anyMatch(id::equals), "la OPT estranea non deve vedere la richiesta");
    }

    @Test
    @DisplayName("CA-01 · la OPT estranea non modifica la richiesta altrui")
    void optEstraneaNonAnnullaLaRichiestaAltrui() {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account estranea = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);

        assertNegatoSenzaModifiche(id,
                () -> richieste.annullaRichiesta(estranea.identita(), id, "Motivo di prova"));
    }

    @Test
    @DisplayName("CA-01 · l'offerta di una OPT è consultabile dalla titolare e negata all'estranea")
    void offertaOptRiservataAllaTitolare() {
        GestioneOffertaOptApi catalogo = scenario.offertaOpt();
        Account titolare = scenario.erogatore(TipoErogatore.OPT);
        Account estranea = scenario.optRichiedente();

        assertFalse(catalogo.elencoOffertaOpt(titolare.identita(), titolare.id()).isEmpty());
        assertNegato(() -> catalogo.elencoOffertaOpt(estranea.identita(), titolare.id()));
    }

    @Test
    @DisplayName("CA-01 · i conteggi di una OPT sono negati all'estranea, anche chiedendo tutte le OPT")
    void conteggiOptRiservatiAllaTitolare() {
        MonitoraggioApi monitoraggio = scenario.monitoraggio(); // prima di preparare dati: sospensione immediata
        Account titolare = scenario.optRichiedente();
        Account estranea = scenario.optRichiedente();
        var trimestre = ScenarioAccessi.TRIMESTRE;

        monitoraggio.consultaConteggiOpt(titolare.identita(), titolare.id(), trimestre, trimestre);
        assertNegato(() -> monitoraggio
                .consultaConteggiOpt(estranea.identita(), titolare.id(), trimestre, trimestre));
        assertNegato(() -> monitoraggio
                .consultaConteggiOpt(estranea.identita(), null, trimestre, trimestre));
    }

    @Test
    @DisplayName("CA-09 · il titolare della richiesta è l'account che la invia, non un dato del client")
    void titolareRicavatoDallIdentitaVerificata() {
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);

        assertEquals(titolare.id(), scenario.istantanea(id).titolareId());
    }

    @ParameterizedTest(name = "CA-09 · ruolo {0} ricavato dai dati persistiti")
    @EnumSource(RuoloUtente.class)
    @DisplayName("CA-09 · la sessione è confermata con il ruolo persistito sul server")
    void ruoloRicavatoDalServer(RuoloUtente ruolo) {
        Account account = switch (ruolo) {
            case BANCO -> scenario.banco();
            case OPT -> scenario.optRichiedente();
            case OPERATORE -> scenario.operatore(TipoErogatore.INTERNO_BANCO);
        };

        IdentitaAutenticata sessione = scenario.autenticazione().verificaAccountAttivo(account.id()).orElseThrow();

        assertEquals(new IdentitaAutenticata(account.id(), ruolo), sessione);
    }
}
