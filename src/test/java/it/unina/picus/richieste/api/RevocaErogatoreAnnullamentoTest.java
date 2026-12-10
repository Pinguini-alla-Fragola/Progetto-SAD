package it.unina.picus.richieste.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRevocaErogatore;
import it.unina.picus.shared.BlackBoxPostgresTest;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * #67: la revoca dell'erogatore annulla le sue pratiche In programmazione e Confermate (BUG-001); la
 * conferma dell'accordo ricontrolla che l'erogatore assegnato non sia stato revocato (BUG-002).
 */
@DisplayName("#67 · Revoca dell'erogatore e conferma dell'accordo")
class RevocaErogatoreAnnullamentoTest extends BlackBoxPostgresTest {

    @ParameterizedTest(name = "la revoca di {0} annulla solo le sue pratiche assegnate e avvisa una volta")
    @EnumSource(TipoErogatore.class)
    void revocaAnnullaLePraticheAssegnate(TipoErogatore tipo) {
        Account titolare = scenario.optRichiedente();
        Account revocato = scenario.erogatore(tipo);
        Account collega = scenario.erogatore(tipo);
        UUID inProgrammazione = scenario.richiestaInProgrammazione(titolare, revocato);
        UUID confermata = scenario.richiestaConfermata(titolare, revocato);
        UUID delCollega = scenario.richiestaInProgrammazione(titolare, collega);
        UUID presaInCarico = scenario.richiestaPresaInCarico(titolare);
        RichiestaDettaglio collegaPrima = scenario.istantanea(delCollega);
        RichiestaDettaglio presaPrima = scenario.istantanea(presaInCarico);

        revoca(tipo, revocato);

        assertAnnullataPerRevoca(inProgrammazione, StatoRichiesta.IN_PROGRAMMAZIONE);
        assertAnnullataPerRevoca(confermata, StatoRichiesta.CONFERMATA);
        assertEquals(collegaPrima, scenario.istantanea(delCollega), "la pratica del collega resta invariata");
        assertEquals(presaPrima, scenario.istantanea(presaInCarico), "la pratica non assegnata resta invariata");
        for (Account destinatario : List.of(scenario.banco(), titolare)) {
            for (UUID id : List.of(inProgrammazione, confermata)) {
                assertEquals(1, avvisiDiAnnullamento(destinatario, id),
                        "un avviso di annullamento atteso per " + destinatario.ruolo());
            }
            assertEquals(0, avvisiDiAnnullamento(destinatario, delCollega), "nessun avviso per il collega");
        }
    }

    @Test
    @DisplayName("la conferma rifiuta un erogatore revocato senza toccare la pratica")
    void confermaRifiutaErogatoreRevocato() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);
        // Revoca diretta sul database: simula un annullamento automatico non riuscito.
        scenario.revoca(erogatore);

        assertConfermaRifiutataSenzaModifiche(id);
    }

    @Test
    @DisplayName("il ritiro dell'offerta dopo l'assegnazione non blocca la conferma, rimandata a Q-20")
    void confermaDopoRitiroOfferta() {
        Account titolare = scenario.optRichiedente();
        Account erogatore = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, erogatore);
        scenario.offertaOpt().ritiraOffertaOpt(erogatore.identita(), scenario.misura());

        var confermata = scenario.coordinamento()
                .confermaAccordo(scenario.banco().identita(), id, ScenarioAccessi.ACCORDO);

        assertEquals(StatoRichiesta.CONFERMATA, confermata.richiesta().stato());
        assertEquals(erogatore.id(), confermata.erogatoreAssegnatoId());
    }

    private void revoca(TipoErogatore tipo, Account erogatore) {
        if (tipo == TipoErogatore.OPT) {
            scenario.amministrazione().revocaUtenzaOpt(scenario.banco().identita(), erogatore.id());
        } else {
            scenario.amministrazione().revocaUtenzaOperatore(scenario.banco().identita(), erogatore.id());
        }
    }

    private void assertAnnullataPerRevoca(UUID id, StatoRichiesta statoPrima) {
        RichiestaDettaglio dopo = scenario.istantanea(id);
        assertEquals(StatoRichiesta.ANNULLATA, dopo.richiesta().stato());
        assertEquals(ServizioAnnullamentoRevocaErogatore.MOTIVO_REVOCA_EROGATORE, dopo.motivoAnnullamento());
        assertEquals(statoPrima, dopo.statoPrimaAnnullamento());
    }

    private void assertConfermaRifiutataSenzaModifiche(UUID id) {
        RichiestaDettaglio prima = scenario.istantanea(id);
        var banco = scenario.banco().identita();
        var coordinamento = scenario.coordinamento();

        assertThrows(ConflittoRichiestaException.class,
                () -> coordinamento.confermaAccordo(banco, id, ScenarioAccessi.ACCORDO));
        assertEquals(prima, scenario.istantanea(id), "la pratica resta In programmazione e senza accordo");
    }

    private long avvisiDiAnnullamento(Account account, UUID richiestaId) {
        return scenario.notifiche().elenco(account.identita(),
                        it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche.TUTTE,
                        new it.unina.picus.shared.Paginazione(0, it.unina.picus.shared.Paginazione.DIMENSIONE_MASSIMA))
                .elementi().stream()
                .filter(a -> a.tipo() == TipoAvviso.RICHIESTA_ANNULLATA && a.richiestaId().equals(richiestaId))
                .count();
    }
}
