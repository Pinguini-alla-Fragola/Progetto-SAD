package it.unina.picus.richieste.api;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.shared.AccessiBlackBoxTest;
import it.unina.picus.shared.ScenarioAccessi;
import it.unina.picus.shared.ScenarioAccessi.Account;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.RicercaRichieste;
import it.unina.picus.shared.Paginazione;

/**
 * #28 — CA-10 … CA-15: chi può annullare, in quali stati, con quale regola sul motivo, chi viene
 * avvisato e cosa accade ripetendo il comando.
 *
 * <p>Ambito per account, dalla tabella di #28: Banco di coordinamento tutte; OPT richiedente quelle
 * inviate; OPT erogatrice quelle assegnate alla propria OPT, anche tramite professionista esterno;
 * operatore interno o esterno quelle assegnate al proprio account. Il motivo è facoltativo solo da
 * Creata. Il solo contatto come candidato non autorizza.</p>
 *
 * <p>Tecniche: tabella decisionale attore × stato × motivo con tutte le combinazioni; valori limite sul
 * motivo; transizioni di stato fino ad Annullata e ripetizione del comando.</p>
 *
 * <p>Scelte da confermare con il team:</p>
 * <ul>
 *   <li>un motivo vuoto o di soli spazi è trattato come mancante (CA-12);</li>
 *   <li>i reinvii senza motivo su Annullata non sono coperti finché la regola non è allineata tra #28 e #54;</li>
 *   <li>la matrice di annullamento di {@code regole-funzionali.md} limita ancora l'annullamento a
 *       Confermata: i test seguono #28, che lo ammette in ogni stato, anche da Rifiutata.</li>
 * </ul>
 */
@DisplayName("#28 CA-10…CA-15 · Annullamento per ruolo, stato e assegnazione")
class AnnullamentoAccessiTest extends AccessiBlackBoxTest {

    /** Le richieste più recenti, in una pagina ampia: quella appena creata è sempre tra queste. */
    private static final RicercaRichieste PIU_RECENTI =
            new RicercaRichieste("", null, true, new Paginazione(0, Paginazione.DIMENSIONE_MASSIMA));

    private static final String MOTIVO = "Evento eccezionale di prova";

    /** Valori limite del motivo mancante: assente, vuoto, soli spazi. */
    private static final String[] MOTIVI_MANCANTI = {null, "", "   "};

    /** Stati da cui si può annullare. */
    private static final List<StatoRichiesta> STATI_ANNULLABILI = List.of(StatoRichiesta.CREATA,
            StatoRichiesta.PRESA_IN_CARICO, StatoRichiesta.IN_PROGRAMMAZIONE, StatoRichiesta.CONFERMATA,
            StatoRichiesta.RIFIUTATA);

    /** Stati in cui un erogatore può risultare assegnato. */
    private static final List<StatoRichiesta> STATI_CON_ASSEGNATO = List.of(StatoRichiesta.IN_PROGRAMMAZIONE,
            StatoRichiesta.CONFERMATA, StatoRichiesta.RIFIUTATA);

    /** Account che possono annullare qualunque richiesta del proprio ambito, assegnata o meno. */
    enum Coordinatore { BANCO, OPT_RICHIEDENTE }

    /** Soggetti da avvisare dopo un annullamento. */
    enum Soggetto { BANCO, OPT_RICHIEDENTE, EROGATORE_ASSEGNATO }

    private Account attore(Coordinatore coordinatore, Account titolare) {
        return coordinatore == Coordinatore.BANCO ? scenario.banco() : titolare;
    }

    // ------------------------------------------------------------------ CA-10

    static Stream<Arguments> coordinatoreEStato() {
        return Stream.of(Coordinatore.values())
                .flatMap(c -> STATI_ANNULLABILI.stream().map(s -> Arguments.of(c, s)));
    }

    @ParameterizedTest(name = "CA-10 · {0} annulla con motivo da {1}")
    @MethodSource("coordinatoreEStato")
    void bancoERichiedenteAnnullanoInQualsiasiStato(Coordinatore coordinatore, StatoRichiesta stato) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaInStato(stato, titolare);
        RichiestaDettaglio prima = scenario.istantanea(id);

        RichiestaSintesi esito = richieste
                .annullaRichiesta(attore(coordinatore, titolare).identita(), id, MOTIVO);

        assertThat(esito.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertDatiConservati(prima, scenario.istantanea(id));
    }

    static Stream<Arguments> erogatoreEStato() {
        return Stream.of(TipoErogatore.values())
                .flatMap(t -> STATI_CON_ASSEGNATO.stream().map(s -> Arguments.of(t, s)));
    }

    @ParameterizedTest(name = "CA-10 · {0} assegnato annulla con motivo da {1}")
    @MethodSource("erogatoreEStato")
    void erogatoreAssegnatoAnnullaInQualsiasiStato(TipoErogatore tipo, StatoRichiesta stato) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account assegnato = scenario.erogatore(tipo);
        UUID id = scenario.richiestaAssegnataInStato(stato, titolare, assegnato);
        RichiestaDettaglio prima = scenario.istantanea(id);

        RichiestaSintesi esito = richieste.annullaRichiesta(assegnato.identita(), id, MOTIVO);

        assertThat(esito.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        RichiestaDettaglio dopo = scenario.istantanea(id);
        assertDatiConservati(prima, dopo);
        assertThat(dopo.erogatoreAssegnatoId()).isEqualTo(assegnato.id());
    }

    @ParameterizedTest(name = "CA-10 · OPT erogatrice tramite professionista esterno annulla da {0}")
    @EnumSource(value = StatoRichiesta.class, names = {"IN_PROGRAMMAZIONE", "CONFERMATA", "RIFIUTATA"})
    void optTramiteProfessionistaAnnulla(StatoRichiesta stato) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account optErogatrice = scenario.erogatoreOptTramiteProfessionista();
        UUID id = scenario.richiestaAssegnataInStato(stato, titolare, optErogatrice);
        RichiestaDettaglio prima = scenario.istantanea(id);

        RichiestaSintesi esito = richieste.annullaRichiesta(optErogatrice.identita(), id, MOTIVO);

        assertThat(esito.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertDatiConservati(prima, scenario.istantanea(id));
    }

    // ------------------------------------------------------------------ CA-11 / CA-12

    @ParameterizedTest(name = "CA-11 · da Creata {0} annulla senza motivo")
    @EnumSource(Coordinatore.class)
    void creataAnnullabileSenzaMotivo(Coordinatore coordinatore) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);

        RichiestaSintesi esito = richieste
                .annullaRichiesta(attore(coordinatore, titolare).identita(), id, null);

        assertThat(esito.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(scenario.istantanea(id).richiesta().stato()).isEqualTo(StatoRichiesta.ANNULLATA);
    }

    static Stream<Arguments> senzaMotivoFuoriDaCreata() {
        return Stream.of(Coordinatore.values()).flatMap(c -> STATI_ANNULLABILI.stream()
                .filter(s -> s != StatoRichiesta.CREATA)
                .flatMap(s -> Stream.of(MOTIVI_MANCANTI).map(m -> Arguments.of(c, s, m))));
    }

    @ParameterizedTest(name = "CA-12 · da {1} {0} senza motivo [{2}] è respinto e nulla cambia")
    @MethodSource("senzaMotivoFuoriDaCreata")
    void senzaMotivoRespintoFuoriDaCreata(Coordinatore coordinatore, StatoRichiesta stato, String motivo) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaInStato(stato, titolare);
        RichiestaDettaglio prima = scenario.istantanea(id);

        assertThatThrownBy(() -> richieste.annullaRichiesta(attore(coordinatore, titolare).identita(), id, motivo))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(scenario.istantanea(id)).as("stato e dati devono restare invariati").isEqualTo(prima);
    }

    @ParameterizedTest(name = "CA-12 · {0} assegnato senza motivo da {1} è respinto")
    @MethodSource("erogatoreEStato")
    void erogatoreSenzaMotivoRespinto(TipoErogatore tipo, StatoRichiesta stato) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account assegnato = scenario.erogatore(tipo);
        UUID id = scenario.richiestaAssegnataInStato(stato, scenario.optRichiedente(), assegnato);
        RichiestaDettaglio prima = scenario.istantanea(id);

        assertThatThrownBy(() -> richieste.annullaRichiesta(assegnato.identita(), id, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(scenario.istantanea(id)).isEqualTo(prima);
    }

    // ------------------------------------------------------------------ CA-13

    @Test
    @DisplayName("CA-13 · una OPT estranea riceve FORBIDDEN in ogni stato")
    void optEstraneaNonAnnulla() {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account estranea = scenario.optRichiedente();
        for (StatoRichiesta stato : STATI_ANNULLABILI) {
            UUID id = scenario.richiestaInStato(stato, scenario.optRichiedente());
            assertNegatoSenzaModifiche(id,
                    () -> richieste.annullaRichiesta(estranea.identita(), id, MOTIVO));
        }
    }

    @ParameterizedTest(name = "CA-13 · {0} soltanto interpellato riceve FORBIDDEN")
    @EnumSource(TipoErogatore.class)
    void candidatoSoltantoInterpellatoNonAnnulla(TipoErogatore tipo) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account interpellato = scenario.erogatore(tipo);
        Account assegnato = scenario.erogatore(tipo);
        UUID id = scenario.richiestaPresaInCarico(titolare);

        // con il contatto ancora in attesa
        ContattoDisponibilita contatto = scenario.interpella(id, interpellato);
        assertNegatoSenzaModifiche(id,
                () -> richieste.annullaRichiesta(interpellato.identita(), id, MOTIVO));

        // dopo il rifiuto del candidato e l'assegnazione a un altro erogatore
        scenario.contatti().rispondiDisponibilita(interpellato, contatto.id(), false);
        scenario.assegna(id, assegnato);
        scenario.coordinamento().confermaAccordo(scenario.banco().identita(), id, ScenarioAccessi.ACCORDO);
        assertNegatoSenzaModifiche(id,
                () -> richieste.annullaRichiesta(interpellato.identita(), id, MOTIVO));
    }

    @ParameterizedTest(name = "CA-13 · un operatore {0} non assegnato riceve FORBIDDEN")
    @EnumSource(value = TipoErogatore.class, names = {"INTERNO_BANCO", "ESTERNO_PAGATO_BANCO"})
    void operatoreNonAssegnatoNonAnnulla(TipoErogatore tipologia) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account collega = scenario.operatore(tipologia);
        UUID assegnataAlCollega = scenario.richiestaConfermata(titolare, scenario.erogatore(tipologia));
        UUID assegnataAOpt = scenario.richiestaConfermata(titolare, scenario.erogatore(TipoErogatore.OPT));

        assertNegatoSenzaModifiche(assegnataAlCollega,
                () -> richieste.annullaRichiesta(collega.identita(), assegnataAlCollega, MOTIVO));
        assertNegatoSenzaModifiche(assegnataAOpt,
                () -> richieste.annullaRichiesta(collega.identita(), assegnataAOpt, MOTIVO));
    }

    @ParameterizedTest(name = "CA-13 · {0} prima soltanto interpellato annulla quando diventa assegnato")
    @EnumSource(TipoErogatore.class)
    void interpellatoPoiAssegnatoAnnulla(TipoErogatore tipo) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account erogatore = scenario.erogatore(tipo);
        UUID id = scenario.richiestaPresaInCarico(scenario.optRichiedente());

        // il solo contatto non autorizza
        ContattoDisponibilita contatto = scenario.interpella(id, erogatore);
        assertNegatoSenzaModifiche(id,
                () -> richieste.annullaRichiesta(erogatore.identita(), id, MOTIVO));

        // l'assegnazione è un'altra relazione autorizzante
        scenario.contatti().rispondiDisponibilita(erogatore, contatto.id(), true);
        scenario.coordinamento().assegnaErogatore(scenario.banco().identita(), contatto.id());
        RichiestaSintesi esito = richieste.annullaRichiesta(erogatore.identita(), id, MOTIVO);

        assertThat(esito.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
    }

    // ------------------------------------------------------------------ CA-14

    static Stream<Arguments> annullatoreEErogatore() {
        return Stream.of(Soggetto.values())
                .flatMap(s -> Stream.of(TipoErogatore.values()).map(t -> Arguments.of(s, t)));
    }

    @ParameterizedTest(name = "CA-14 · annullamento di {0} da In programmazione con {1} assegnato: avvisi e dati")
    @MethodSource("annullatoreEErogatore")
    void annullamentoValidoAvvisaICoinvolti(Soggetto annullatore, TipoErogatore tipo) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account assegnato = scenario.erogatore(tipo);
        UUID id = scenario.richiestaInProgrammazione(titolare, assegnato);
        RichiestaDettaglio prima = scenario.istantanea(id);
        List<ContattoDisponibilita> contattiPrima = contatti(id);
        Account attore = switch (annullatore) {
            case BANCO -> scenario.banco();
            case OPT_RICHIEDENTE -> titolare;
            case EROGATORE_ASSEGNATO -> assegnato;
        };

        richieste.annullaRichiesta(attore.identita(), id, MOTIVO);

        assertDatiConservati(prima, scenario.istantanea(id));
        assertThat(contatti(id)).as("i contatti di disponibilità registrati sono conservati").isEqualTo(contattiPrima);
        // CA-14 elenca Banco, OPT richiedente ed erogatore assegnato; la #383 esclude chi annulla
        for (Account destinatario : List.of(scenario.banco(), titolare, assegnato)) {
            assertThat(avvisiDiAnnullamento(destinatario, id))
                    .as("avvisi di annullamento per " + destinatario.ruolo())
                    .isEqualTo(destinatario.equals(attore) ? 0 : 1);
        }
    }

    @ParameterizedTest(name = "CA-14 · da Creata, senza erogatore, l'annullamento di {0} avvisa Banco e OPT richiedente")
    @EnumSource(Coordinatore.class)
    void annullamentoDaCreataAvvisaBancoERichiedente(Coordinatore coordinatore) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account banco = scenario.banco(); // esiste prima dell'annullamento: se non annulla, ne riceve l'avviso
        UUID id = scenario.richiestaCreata(titolare);

        Account attore = attore(coordinatore, titolare);
        richieste.annullaRichiesta(attore.identita(), id, null);

        for (Account destinatario : List.of(banco, titolare)) {
            assertThat(avvisiDiAnnullamento(destinatario, id))
                    .as("avvisi di annullamento per " + destinatario.ruolo())
                    .isEqualTo(destinatario.equals(attore) ? 0 : 1);
        }
    }

    // ------------------------------------------------------------------ CA-15

    static Stream<Arguments> coordinatoreEMotivoDellaRipetizione() {
        return Stream.of(Coordinatore.values())
                .map(c -> Arguments.of(c, MOTIVO));
    }

    @ParameterizedTest(name = "CA-15 · {0} ripete l''annullamento con motivo [{1}]: resta Annullata e la ricerca chiusa")
    @MethodSource("coordinatoreEMotivoDellaRipetizione")
    void ripetizioneNonRiapreLaRicerca(Coordinatore coordinatore, String motivoDellaRipetizione) {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        Account assegnato = scenario.erogatore(TipoErogatore.OPT);
        UUID id = scenario.richiestaInProgrammazione(titolare, assegnato);
        Account attore = attore(coordinatore, titolare);
        richieste.annullaRichiesta(attore.identita(), id, MOTIVO);
        RichiestaDettaglio dopoIlPrimo = scenario.istantanea(id);
        long avvisiBancoDopoIlPrimo = avvisiDiAnnullamento(scenario.banco(), id);
        long avvisiTitolareDopoIlPrimo = avvisiDiAnnullamento(titolare, id);
        long avvisiAssegnatoDopoIlPrimo = avvisiDiAnnullamento(assegnato, id);

        RichiestaSintesi ripetuto = richieste.annullaRichiesta(attore.identita(), id, motivoDellaRipetizione);

        assertThat(ripetuto.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(scenario.istantanea(id)).as("il secondo comando non cambia dati").isEqualTo(dopoIlPrimo);
        assertThat(avvisiDiAnnullamento(scenario.banco(), id))
                .as("il reinvio non deve generare un nuovo avviso per il Banco").isEqualTo(avvisiBancoDopoIlPrimo);
        assertThat(avvisiDiAnnullamento(titolare, id))
                .as("il reinvio non deve generare un nuovo avviso per la OPT titolare")
                .isEqualTo(avvisiTitolareDopoIlPrimo);
        assertThat(avvisiDiAnnullamento(assegnato, id))
                .as("il reinvio non deve generare un nuovo avviso per l'erogatore assegnato")
                .isEqualTo(avvisiAssegnatoDopoIlPrimo);
        var banco = scenario.banco().identita();
        assertThat(scenario.consultazione().codaBanco(banco, PIU_RECENTI).elementi()).as("la richiesta non torna in coda")
                .extracting(RichiestaSintesi::id).doesNotContain(id);
        var coordinamento = scenario.coordinamento();
        assertThatThrownBy(() -> coordinamento.cercaErogatoriOrdinati(banco, id))
                .as("la ricerca resta chiusa").isInstanceOf(IllegalStateException.class);
    }

    // ------------------------------------------------------------------ STATE-105

    @Test
    @DisplayName("STATE-105 · con uno stato visto superato non annulla; ripetere dopo l'annullamento resta idempotente")
    void statoVistoSuperato() {
        ServizioAnnullamentoRichieste richieste = scenario.annullamento();
        Account titolare = scenario.optRichiedente();
        UUID id = scenario.richiestaCreata(titolare);

        assertThatThrownBy(() -> richieste.annullaRichiesta(titolare.identita(), id, null,
                Set.of(StatoRichiesta.PRESA_IN_CARICO))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> richieste.annullaRichiesta(titolare.identita(), id, null, Set.of()))
                .as("una precondizione senza stati ammessi non annulla").isInstanceOf(IllegalStateException.class);
        assertThat(scenario.istantanea(id).richiesta().stato()).isEqualTo(StatoRichiesta.CREATA);

        richieste.annullaRichiesta(titolare.identita(), id, null, Set.of(StatoRichiesta.CREATA));
        RichiestaSintesi ripetuta = richieste.annullaRichiesta(titolare.identita(), id, null,
                Set.of(StatoRichiesta.CREATA));
        assertThat(ripetuta.stato()).isEqualTo(StatoRichiesta.ANNULLATA);
    }

    // ------------------------------------------------------------------ supporto

    /** Stato Annullata con titolare, erogatore, dati della richiesta e accordo invariati. */
    private static void assertDatiConservati(RichiestaDettaglio prima, RichiestaDettaglio dopo) {
        assertThat(dopo.richiesta().stato()).isEqualTo(StatoRichiesta.ANNULLATA);
        assertThat(dopo.richiesta().id()).isEqualTo(prima.richiesta().id());
        assertThat(dopo.richiesta().inviataIl()).isEqualTo(prima.richiesta().inviataIl());
        assertThat(dopo.richiesta().misuraId()).isEqualTo(prima.richiesta().misuraId());
        assertThat(dopo.titolareId()).isEqualTo(prima.titolareId());
        assertThat(dopo.tipoDestinatario()).isEqualTo(prima.tipoDestinatario());
        assertThat(dopo.comuneCodice()).isEqualTo(prima.comuneCodice());
        assertThat(dopo.description()).isEqualTo(prima.description());
        assertThat(dopo.erogatoreAssegnatoId()).isEqualTo(prima.erogatoreAssegnatoId());
        assertThat(dopo.accordo()).isEqualTo(prima.accordo());
    }

    /** Contatti di disponibilità della richiesta letti dal Banco. */
    private List<ContattoDisponibilita> contatti(UUID richiestaId) {
        return scenario.contatti().elencoContatti(scenario.banco(), richiestaId);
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
