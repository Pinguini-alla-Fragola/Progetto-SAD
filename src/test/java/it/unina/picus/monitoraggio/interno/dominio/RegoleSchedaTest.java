package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * #364 · Le regole della scheda sul modello del committente: ogni numero c'è ed è un intero da 0 a 999.999, le fasce
 * d'età fanno donne più uomini, i «di cui» e i nuclei accompagnati non superano il loro totale. L'operatore dichiara
 * nascita, inquadramento e almeno una figura professionale con le sue ore, l'OPT solo l'attività. Gli errori arrivano
 * tutti insieme, con il percorso del campo.
 */
@Tag("unit")
@DisplayName("Regole della scheda trimestrale")
class RegoleSchedaTest {

    private static final LocalDate OGGI = LocalDate.of(2026, 12, 8);
    private static final Attivita ATTIVITA = new Attivita(new Nuclei(24, 9, 3), new Destinatari(31, 27),
            new FasceEta(12, 9, 29, 8), new DiCui(4, 6, 9, 2));
    private static final LocalDate NATO_NEL_1985 = LocalDate.of(1985, 8, 1);
    private static final Inquadramento INQUADRAMENTO = new Inquadramento("  Napoli ", NATO_NEL_1985,
            TipologiaContratto.PART_TIME_INDETERMINATO, Livello.D1, new BigDecimal("18.4"));
    private static final List<FiguraProfessionale> AMMESSE = FigureDiProva.delModello();

    private static Map<String, String> errori(TipoScheda tipo, DatiScheda dati) {
        return errori(tipo, ricevuti(dati));
    }

    private static Map<String, String> errori(TipoScheda tipo, DatiRicevuti dati) {
        return catchThrowableOfType(DatiSchedaNonValidiException.class,
                () -> RegoleScheda.verifica(tipo, dati, OGGI, AMMESSE)).campi();
    }

    private static DatiScheda verifica(TipoScheda tipo, DatiScheda dati) {
        return RegoleScheda.verifica(tipo, ricevuti(dati), OGGI, AMMESSE);
    }

    /** I dati come arrivano dal client; un gruppo {@code null} manca anche nei dati ricevuti. */
    private static DatiRicevuti ricevuti(DatiScheda dati) {
        if (dati == null) {
            return null;
        }
        Inquadramento i = dati.inquadramento();
        Attivita a = dati.attivita();
        List<DatiRicevuti.OreRicevute> figure = i == null ? null : dati.figure().stream()
                .map(voce -> new DatiRicevuti.OreRicevute(voce.figura(), voce.ore())).toList();
        return new DatiRicevuti(i == null ? null : new DatiRicevuti.InquadramentoRicevuto(i.luogoNascita(),
                i.dataNascita(), i.contratto(), i.livello(), i.costoOrario()), figure,
                a == null ? null : new DatiRicevuti.AttivitaRicevuta(
                        a.nuclei() == null ? null : new DatiRicevuti.NucleiRicevuti(a.nuclei().incontrati(),
                                a.nuclei().serviziPubblici(), a.nuclei().serviziPrivati()),
                        a.destinatari() == null ? null : new DatiRicevuti.DestinatariRicevuti(a.destinatari().donne(),
                                a.destinatari().uomini()),
                        a.eta() == null ? null : new DatiRicevuti.EtaRicevuta(a.eta().minori(), a.eta().da18a29(),
                                a.eta().da30a64(), a.eta().da65()),
                        a.diCui() == null ? null : new DatiRicevuti.DiCuiRicevuti(a.diCui().disabilita(),
                                a.diCui().paesiTerzi(), a.diCui().stranieriMinoranze(), a.diCui().senzaDimora())));
    }

    /** Scheda di un operatore che dichiara una sola figura, l'assistente sociale, con le ore indicate. */
    private static DatiScheda operatore(Inquadramento inquadramento, String ore) {
        return new DatiScheda(inquadramento, List.of(new OreFigura(FigureDiProva.ASSISTENTE_SOCIALE,
                "Assistente sociale", ore == null ? null : new BigDecimal(ore))), ATTIVITA);
    }

    /** Dati ricevuti di un operatore con le figure indicate, in quest'ordine. */
    private static DatiRicevuti conFigure(DatiRicevuti.OreRicevute... figure) {
        DatiRicevuti base = ricevuti(operatore(INQUADRAMENTO, "1"));
        return new DatiRicevuti(base.inquadramento(), figure == null ? null : List.of(figure), base.attivita());
    }

    private static DatiRicevuti.OreRicevute ore(UUID figura, String ore) {
        return new DatiRicevuti.OreRicevute(figura, ore == null ? null : new BigDecimal(ore));
    }

    /** Inquadramento in collaborazione, che non richiede il livello. */
    private static Inquadramento collaborazione(String luogo, LocalDate nascita, BigDecimal costoOrario) {
        return new Inquadramento(luogo, nascita, TipologiaContratto.CO_CO_CO, null, costoOrario);
    }

    @Test
    @DisplayName("La scheda di un operatore valida torna con il luogo ripulito e ore e costo a due decimali")
    void operatoreValido() {
        DatiScheda dati = verifica(TipoScheda.OPERATORE, operatore(INQUADRAMENTO, "126.5"));

        assertThat(dati.inquadramento().luogoNascita()).isEqualTo("Napoli");
        assertThat(dati.inquadramento().costoOrario()).isEqualByComparingTo("18.40")
                .extracting(BigDecimal::scale).isEqualTo(2);
        assertThat(dati.ore()).isEqualTo(new BigDecimal("126.50"));
        assertThat(dati.figure()).containsExactly(
                new OreFigura(FigureDiProva.ASSISTENTE_SOCIALE, "Assistente sociale", new BigDecimal("126.50")));
        assertThat(dati.attivita()).isEqualTo(ATTIVITA);
    }

    @Test
    @DisplayName("Più figure tornano nell'ordine dell'elenco del Banco e le ore del trimestre sono la loro somma")
    void piuFigure() {
        DatiScheda dati = RegoleScheda.verifica(TipoScheda.OPERATORE,
                conFigure(ore(FigureDiProva.MEDIATORE, "12.5"), ore(FigureDiProva.ASSISTENTE_SOCIALE, "30")), OGGI,
                AMMESSE);

        assertThat(dati.figure()).extracting(OreFigura::nome)
                .containsExactly("Assistente sociale", "Mediatore socio culturale");
        assertThat(dati.figure()).extracting(OreFigura::ore)
                .containsExactly(new BigDecimal("30.00"), new BigDecimal("12.50"));
        assertThat(dati.ore()).isEqualTo(new BigDecimal("42.50"));
    }

    @Test
    @DisplayName("Senza figure la scheda non parte: l'elenco vuoto vale come mancante")
    void nessunaFigura() {
        assertThat(errori(TipoScheda.OPERATORE, conFigure((DatiRicevuti.OreRicevute[]) null))).containsExactly(
                Map.entry("figure", "Aggiungi almeno una figura professionale con le sue ore."));
        assertThat(errori(TipoScheda.OPERATORE, conFigure())).containsOnlyKeys("figure");
    }

    @Test
    @DisplayName("Ogni figura si sceglie fra quelle ammesse, una volta sola e con le sue ore")
    void figureNonValide() {
        UUID spenta = UUID.randomUUID();

        assertThat(errori(TipoScheda.OPERATORE, conFigure(ore(FigureDiProva.PSICOLOGO, "10"),
                ore(FigureDiProva.PSICOLOGO, "5"), ore(spenta, "1"), ore(null, "2"),
                ore(FigureDiProva.MEDIATORE, null)))).containsOnly(
                Map.entry("figure[1].figura", "Hai già aggiunto questa figura."),
                Map.entry("figure[2].figura", "Questa figura non si può più scegliere: scegline un'altra."),
                Map.entry("figure[3].figura", "Scegli la figura professionale."),
                Map.entry("figure[4].ore", "Indica le ore prestate in questa figura."));
    }

    @Test
    @DisplayName("Le ore di tutte le figure insieme non superano le 2.208 di un trimestre")
    void sommaOltreIlTrimestre() {
        assertThat(errori(TipoScheda.OPERATORE, conFigure(ore(FigureDiProva.PSICOLOGO, "2000"),
                ore(FigureDiProva.MEDIATORE, "208.5")))).containsExactly(Map.entry("figure",
                "Le ore delle figure fanno 2.208,50: in un trimestre non possono superare 2.208."));
    }

    @Test
    @DisplayName("Le OPT inviano solo l'attività: inquadramento e figure sono rifiutati")
    void opt() {
        assertThat(verifica(TipoScheda.OPT, new DatiScheda(null, null, ATTIVITA)))
                .isEqualTo(new DatiScheda(null, null, ATTIVITA));
        assertThat(errori(TipoScheda.OPT, conFigure(ore(FigureDiProva.PSICOLOGO, "10"))))
                .containsOnlyKeys("inquadramento", "figure");
    }

    @Test
    @DisplayName("Una scheda vuota segnala ogni campo, e un numero mancante non diventa zero")
    void schedaVuota() {
        Map<String, String> operatore = errori(TipoScheda.OPERATORE, (DatiRicevuti) null);
        assertThat(operatore).containsKeys("inquadramento.luogoNascita", "inquadramento.dataNascita",
                "inquadramento.contratto", "inquadramento.costoOrario", "figure",
                "attivita.nuclei.incontrati", "attivita.destinatari.donne", "attivita.eta.da65",
                "attivita.diCui.senzaDimora").hasSize(18);
        assertThat(operatore.get("attivita.eta.minori")).isEqualTo("Indica un numero, anche 0.");

        Map<String, String> opt = errori(TipoScheda.OPT, new DatiScheda(null, null,
                new Attivita(new Nuclei(1, 0, 0), null, null, null)));
        assertThat(opt).hasSize(10).doesNotContainKey("attivita.nuclei.incontrati");
    }

    @ParameterizedTest(name = "{0} non è un numero ammesso")
    @ValueSource(ints = {-1, 1_000_000})
    @DisplayName("Ogni numero va da 0 a 999.999")
    void numeriFuoriIntervallo(int valore) {
        Attivita attivita = new Attivita(new Nuclei(valore, 0, 0), new Destinatari(1, 0), new FasceEta(1, 0, 0, 0),
                new DiCui(0, 0, 0, 0));

        assertThat(errori(TipoScheda.OPT, new DatiScheda(null, null, attivita)))
                .containsExactly(Map.entry("attivita.nuclei.incontrati", "Usa un numero intero da 0 a 999.999."));
    }

    @Test
    @DisplayName("Le fasce d'età fanno donne più uomini: il messaggio dice quanto fanno e quanto devono fare")
    void fasceEta() {
        Attivita attivita = new Attivita(new Nuclei(1, 0, 0), new Destinatari(1031, 27), new FasceEta(12, 9, 27, 8),
                new DiCui(0, 0, 0, 0));

        assertThat(errori(TipoScheda.OPT, new DatiScheda(null, null, attivita))).containsExactly(Map.entry(
                "attivita.eta", "Le fasce d'età fanno 56: devono fare 1.058, come donne più uomini."));
    }

    @Test
    @DisplayName("I «di cui» non superano i destinatari e i nuclei accompagnati non superano gli incontrati")
    void quadrature() {
        Attivita attivita = new Attivita(new Nuclei(5, 6, 5), new Destinatari(3, 2), new FasceEta(5, 0, 0, 0),
                new DiCui(5, 6, 0, 7));

        assertThat(errori(TipoScheda.OPT, new DatiScheda(null, null, attivita))).containsOnly(
                Map.entry("attivita.nuclei.serviziPubblici", "Non può superare i nuclei incontrati (5)."),
                Map.entry("attivita.diCui.paesiTerzi", "Non può superare i destinatari finali (5)."),
                Map.entry("attivita.diCui.senzaDimora", "Non può superare i destinatari finali (5)."));
    }

    @Test
    @DisplayName("Con un contratto da dipendente il livello serve; per gli altri contratti no")
    void livello() {
        Inquadramento senzaLivello = new Inquadramento("Napoli", NATO_NEL_1985,
                TipologiaContratto.FULL_TIME_DETERMINATO, null, BigDecimal.TEN);
        assertThat(errori(TipoScheda.OPERATORE, operatore(senzaLivello, "10")))
                .containsOnlyKeys("inquadramento.livello");

        Inquadramento collaborazione = collaborazione("Napoli", NATO_NEL_1985, BigDecimal.TEN);
        assertThat(verifica(TipoScheda.OPERATORE, operatore(collaborazione, "10"))
                .inquadramento().livello()).isNull();
    }

    @ParameterizedTest(name = "{0} ore non sono ammesse")
    @ValueSource(strings = {"2208.01", "-1", "10.125"})
    @DisplayName("Ore di ogni figura fino a 2.208, con al massimo due decimali e mai negative")
    void oreNonAmmesse(String ore) {
        assertThat(errori(TipoScheda.OPERATORE, operatore(INQUADRAMENTO, ore))).containsExactly(Map.entry(
                "figure[0].ore", "Usa un numero di ore fino a 2.208, con al massimo due decimali."));
    }

    @Test
    @DisplayName("Le ore al limite di 2.208 sono accettate; il costo orario va fino a 9.999,99 €")
    void oreAlLimiteECosto() {
        assertThat(verifica(TipoScheda.OPERATORE, operatore(INQUADRAMENTO, "2208.000")).ore())
                .isEqualTo(new BigDecimal("2208.00"));
        Inquadramento caro = collaborazione("Napoli", NATO_NEL_1985, new BigDecimal("10000"));
        assertThat(errori(TipoScheda.OPERATORE, operatore(caro, "10")))
                .containsOnlyKeys("inquadramento.costoOrario");
    }

    static Stream<LocalDate> nascitaFuoriIntervallo() {
        return Stream.of(LocalDate.of(1899, 12, 31), OGGI.minusYears(16).plusDays(1));
    }

    @ParameterizedTest(name = "Nato il {0}: data rifiutata")
    @MethodSource("nascitaFuoriIntervallo")
    @DisplayName("La data di nascita va dal 1900 a sedici anni fa")
    void dataDiNascita(LocalDate data) {
        assertThat(errori(TipoScheda.OPERATORE, operatore(collaborazione("Napoli", data, BigDecimal.TEN), "10")))
                .containsOnlyKeys("inquadramento.dataNascita");
    }

    static Stream<String> luoghiNonValidi() {
        return Stream.of("x".repeat(101), "Napoli\u0007", "   ");
    }

    @ParameterizedTest(name = "Luogo «{0}»: rifiutato")
    @MethodSource("luoghiNonValidi")
    @DisplayName("Il luogo di nascita ha al massimo 100 caratteri leggibili")
    void luogoDiNascita(String luogo) {
        Inquadramento inquadramento = collaborazione(luogo, OGGI.minusYears(16), BigDecimal.TEN);

        assertThat(errori(TipoScheda.OPERATORE, operatore(inquadramento, "10")))
                .containsOnlyKeys("inquadramento.luogoNascita");
    }

    @Test
    @DisplayName("Il messaggio generale invita a controllare i campi")
    void messaggio() {
        assertThatThrownBy(() -> verifica(TipoScheda.OPT, null))
                .isInstanceOf(DatiSchedaNonValidiException.class).hasMessage("Controlla i campi evidenziati.");
    }
}
