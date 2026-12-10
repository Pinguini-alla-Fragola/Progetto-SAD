package it.unina.picus.richieste.api;


import static org.assertj.core.api.Assertions.assertThat;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.monitoraggio.interno.applicazione.FiltroInvii;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.Voce;
import it.unina.picus.shared.AccessiBlackBoxTest;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.RicercaRichieste;
import it.unina.picus.shared.Paginazione;

/**
 * #28 — CA-05 e CA-06: il Banco di coordinamento consulta richieste, disponibilità e schede necessarie alle
 * funzioni autorizzate. Controllo complementare: le stesse funzioni sono negate a OPT e operatori,
 * perché l'account Operatore interno non equivale al ruolo Banco.
 *
 * <p>Tecniche: matrice azione × ruolo per le tre azioni di CA-06 (presa in carico, conferma
 * dell'accordo, rifiuto definitivo), ciascuna sul proprio stato minimo e con il controllo positivo del
 * Banco; la OPT titolare è provata a parte, perché è la classe di attori più vicina ai permessi del
 * Banco sulla propria richiesta.</p>
 *
 * <p>La classe sta in {@code richieste.api} perché verifica soprattutto coda, dettaglio e contatti;
 * contiene anche alcune verifiche su schede e conteggi di Monitoraggio.</p>
 */
@DisplayName("#28 CA-05/CA-06 · Funzioni di coordinamento e rendicontazione del Banco")
class BancoCoordinamentoAccessiTest extends AccessiBlackBoxTest {

    /** Le richieste più recenti, in una pagina ampia: quella appena creata è sempre tra queste. */
    private static final RicercaRichieste PIU_RECENTI =
            new RicercaRichieste("", null, true, new Paginazione(0, Paginazione.DIMENSIONE_MASSIMA));

    @Test
    @DisplayName("CA-05 · il Banco consulta la coda e il dettaglio completo della richiesta")
    void bancoConsultaCodaEDettaglio() {
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);
        IdentitaAutenticata banco = scenario.banco().identita();

        assertThat(scenario.consultazione().codaBanco(banco, PIU_RECENTI).elementi()).as("la richiesta è nella coda del Banco")
                .extracting(RichiestaSintesi::id).contains(id);
        RichiestaDettaglio dettaglio = scenario.consultazione().consultaRichiesta(banco, id);
        assertThat(dettaglio.titolareId()).isEqualTo(titolare.id());
        assertThat(dettaglio.description()).isEqualTo(ScenarioAccessi.DESCRIZIONE);
    }

    @Test
    @DisplayName("CA-05 · il Banco consulta contatti e risposte di disponibilità")
    void bancoConsultaDisponibilita() {
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(TipoErogatore.OPT);
        ContattoDisponibilita contatto = scenario.richiestaConContatto(titolare, interpellato);
        scenario.contatti().rispondiDisponibilita(interpellato, contatto.id(), false);

        var contatti = scenario.contatti().elencoContatti(scenario.banco(), contatto.richiestaId());

        assertThat(contatti).as("il contatto dell'erogatore interpellato risulta non disponibile")
                .anySatisfy(c -> assertThat(c).extracting(c1 -> c1.id(), c1 -> c1.erogatoreId(), c1 -> c1.esito())
                        .containsExactly(contatto.id(), interpellato.id(), EsitoContatto.NON_DISPONIBILE));
    }

    @ParameterizedTest(name = "CA-05 · il Banco consulta la scheda di un operatore {0} e il quadro del trimestre")
    @EnumSource(value = TipoErogatore.class, names = {"INTERNO_BANCO", "ESTERNO_PAGATO_BANCO"})
    void bancoConsultaSchede(TipoErogatore tipologia) {
        Account operatore = scenario.operatore(tipologia);
        UUID schedaId = scenario.schedaInviata(operatore);
        IdentitaAutenticata banco = scenario.banco().identita();

        assertThat(scenario.consultazioneSchede().scheda(banco, schedaId).sintesi().autoreId())
                .isEqualTo(operatore.id());
        assertThat(scenario.riepilogoTrimestri().invii(banco, ScenarioAccessi.TRIMESTRE, TipoScheda.OPERATORE,
                        FiltroInvii.INVIATE, null, new Paginazione(0, 100)).elementi())
                .as("la scheda è tra gli invii del trimestre")
                .extracting(invio -> invio.scheda().id()).contains(schedaId);
    }

    @Test
    @DisplayName("CA-05 · il Banco consulta i conteggi di ogni OPT, ciascuna con i propri valori, e i totali")
    void bancoConsultaConteggi() {
        Account optA = scenario.optRichiedente();
        Account optB = scenario.optRichiedente();
        UUID schedaA = scenario.conteggiInviati(optA);
        UUID schedaB = scenario.conteggiInviati(optB);
        IdentitaAutenticata banco = scenario.banco().identita();

        assertThat(scenario.consultazioneSchede().scheda(banco, schedaA).sintesi().autoreId()).isEqualTo(optA.id());
        assertThat(scenario.consultazioneSchede().scheda(banco, schedaB).sintesi().autoreId()).isEqualTo(optB.id());
        var totali = scenario.riepilogoTrimestri().riepilogo(banco, ScenarioAccessi.TRIMESTRE).totali()
                .perTipo().get(TipoScheda.OPT);
        assertThat(totali.schede()).as("il quadro conta le schede di entrambe le OPT").isGreaterThanOrEqualTo(2);
        assertThat(totali.di(Voce.DONNE)).as("il quadro somma i valori di entrambe le OPT")
                .isGreaterThanOrEqualTo(2L * ScenarioAccessi.datiSchedaOpt().attivita().destinatari().donne());
    }

    /** Ruoli diversi dal Banco, inclusi gli operatori interni. */
    enum NonBanco { OPT, OPERATORE_INTERNO, OPERATORE_ESTERNO }

    /** Azioni riservate al Banco elencate da CA-06. */
    enum AzioneBanco { PRESA_IN_CARICO, CONFERMA_ACCORDO, RIFIUTO_DEFINITIVO }

    private Account account(NonBanco ruolo) {
        return switch (ruolo) {
            case OPT -> scenario.optRichiedente();
            case OPERATORE_INTERNO -> scenario.operatore(TipoErogatore.INTERNO_BANCO);
            case OPERATORE_ESTERNO -> scenario.operatore(TipoErogatore.ESTERNO_PAGATO_BANCO);
        };
    }

    /** Stato minimo da cui l'azione è eseguibile dal Banco. */
    private UUID statoMinimo(AzioneBanco azione) {
        Account titolare = scenario.optRichiedente();
        return switch (azione) {
            case PRESA_IN_CARICO -> scenario.richiestaCreata(titolare);
            case CONFERMA_ACCORDO -> scenario.richiestaInProgrammazione(titolare, scenario.erogatore(TipoErogatore.OPT));
            case RIFIUTO_DEFINITIVO -> scenario.richiestaPresaInCarico(titolare);
        };
    }

    private void esegui(AzioneBanco azione, IdentitaAutenticata attore, UUID richiestaId) {
        switch (azione) {
            case PRESA_IN_CARICO -> scenario.coordinamento().prendiInCarico(attore, richiestaId);
            case CONFERMA_ACCORDO -> scenario.coordinamento().confermaAccordo(attore, richiestaId, ScenarioAccessi.ACCORDO);
            case RIFIUTO_DEFINITIVO -> scenario.coordinamento().rifiutaRichiesta(attore, richiestaId);
        }
    }

    static Stream<Arguments> azioneERuolo() {
        return Stream.of(AzioneBanco.values())
                .flatMap(azione -> Stream.of(NonBanco.values()).map(ruolo -> Arguments.of(azione, ruolo)));
    }

    @ParameterizedTest(name = "CA-06 · {0} negata a {1}; il Banco la esegue sullo stesso stato")
    @MethodSource("azioneERuolo")
    void azioneRiservataAlBanco(AzioneBanco azione, NonBanco ruolo) {
        UUID id = statoMinimo(azione);
        IdentitaAutenticata attore = account(ruolo).identita();

        assertNegatoSenzaModifiche(id, () -> esegui(azione, attore, id));

        // controllo positivo: sullo stesso stato l'azione è consentita al Banco
        esegui(azione, scenario.banco().identita(), id);
    }

    @Test
    @DisplayName("CA-06 · la OPT titolare non prende in carico né rifiuta la propria richiesta")
    void titolareNonCoordinaLaPropriaRichiesta() {
        Account titolare = scenario.optRichiedente();
        UUID creata = scenario.richiestaCreata(titolare);
        UUID presaInCarico = scenario.richiestaPresaInCarico(titolare);
        UUID inProgrammazione = scenario.richiestaInProgrammazione(titolare, scenario.erogatore(TipoErogatore.OPT));
        IdentitaAutenticata identita = titolare.identita();

        assertNegatoSenzaModifiche(creata, () -> scenario.coordinamento().prendiInCarico(identita, creata));
        assertNegatoSenzaModifiche(presaInCarico, () -> scenario.coordinamento().rifiutaRichiesta(identita, presaInCarico));
        assertNegatoSenzaModifiche(inProgrammazione,
                () -> scenario.coordinamento().rifiutaRichiesta(identita, inProgrammazione));
    }

    @ParameterizedTest(name = "CA-06 · operatore {0} non assegnato non rifiuta una richiesta In programmazione")
    @EnumSource(value = TipoErogatore.class, names = {"INTERNO_BANCO", "ESTERNO_PAGATO_BANCO"})
    void operatoreNonRifiutaInProgrammazione(TipoErogatore tipologia) {
        Account operatore = scenario.operatore(tipologia);
        UUID id = scenario.richiestaInProgrammazione(scenario.optRichiedente(), scenario.erogatore(TipoErogatore.OPT));

        assertNegatoSenzaModifiche(id, () -> scenario.coordinamento().rifiutaRichiesta(operatore.identita(), id));
    }
}
