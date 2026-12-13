package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.monitoraggio.interno.dominio.RegoleFigure.FiguraRicevuta;

/**
 * Regole dell'elenco delle figure professionali che il Banco salva tutto insieme: nomi unici senza badare alle
 * maiuscole, almeno una figura attiva, identificativi dell'elenco in vigore, e una figura usata in una scheda che si
 * disattiva ma non si elimina. Le tre figure iniziali seguono le stesse regole delle altre.
 */
@Tag("unit")
@DisplayName("Regole dell'elenco delle figure professionali")
class RegoleFigureTest {

    private static final UUID NUOVA = UUID.fromString("00000000-0000-0000-0000-00000000abcd");
    private static final FigureProfessionali IN_VIGORE = FigureDiProva.elencoIniziale();

    private static List<FiguraProfessionale> verifica(Map<UUID, Long> usi, FiguraRicevuta... ricevute) {
        return RegoleFigure.verifica(Arrays.asList(ricevute), IN_VIGORE, usi, () -> NUOVA);
    }

    private static Map<String, String> errori(FiguraRicevuta... ricevute) {
        return catchThrowableOfType(DatiSchedaNonValidiException.class,
                () -> verifica(Map.of(), ricevute)).campi();
    }

    private static FiguraRicevuta esistente(UUID id, String nome, boolean attiva) {
        return new FiguraRicevuta(id, nome, attiva);
    }

    @Test
    @DisplayName("Aggiungere, rinominare, spegnere ed eliminare una figura mai usata: l'ordine è quello ricevuto")
    void nuovoElenco() {
        List<FiguraProfessionale> figure = verifica(Map.of(),
                new FiguraRicevuta(null, "  Educatore \t professionale ", true),
                esistente(FigureDiProva.PSICOLOGO, "Psicoterapeuta", false),
                esistente(FigureDiProva.ASSISTENTE_SOCIALE, "Assistente sociale", true));

        assertThat(figure).containsExactly(new FiguraProfessionale(NUOVA, "Educatore professionale", true),
                new FiguraProfessionale(FigureDiProva.PSICOLOGO, "Psicoterapeuta", false),
                new FiguraProfessionale(FigureDiProva.ASSISTENTE_SOCIALE, "Assistente sociale", true));
    }

    @Test
    @DisplayName("Anche le tre figure iniziali si eliminano, se nessuna scheda le dichiara")
    void figureInizialiEliminabili() {
        assertThat(verifica(Map.of(FigureDiProva.PSICOLOGO, 0L), new FiguraRicevuta(null, "Educatore", true)))
                .extracting(FiguraProfessionale::nome).containsExactly("Educatore");
    }

    @Test
    @DisplayName("Una figura dichiarata in una scheda non si elimina: conflitto con il nome e le schede")
    void figuraUsataNonSiElimina() {
        assertThatThrownBy(() -> verifica(Map.of(FigureDiProva.MEDIATORE, 3L),
                esistente(FigureDiProva.ASSISTENTE_SOCIALE, "Assistente sociale", true),
                esistente(FigureDiProva.PSICOLOGO, "Psicologo", true)))
                .isInstanceOf(ConflittoMonitoraggioException.class)
                .hasMessage("«Mediatore socio culturale» è dichiarata in 3 schede: non si può eliminare, si può "
                        + "disattivare. Ricarica le figure e riprova.");
        assertThat(verifica(Map.of(FigureDiProva.MEDIATORE, 3L),
                esistente(FigureDiProva.MEDIATORE, "Mediatore socio culturale", false),
                esistente(FigureDiProva.PSICOLOGO, "Psicologo", true))).hasSize(2);
    }

    @Test
    @DisplayName("Nomi unici senza badare alle maiuscole, non vuoti, fino a 80 caratteri senza caratteri di controllo")
    void nomi() {
        assertThat(errori(esistente(FigureDiProva.ASSISTENTE_SOCIALE, "Psicologo", true),
                esistente(FigureDiProva.PSICOLOGO, "PSICOLOGO", true),
                new FiguraRicevuta(null, " ", true),
                new FiguraRicevuta(null, "x".repeat(81), true),
                new FiguraRicevuta(null, "Educatore\u0007", true),
                new FiguraRicevuta(null, null, true))).containsOnly(
                Map.entry("figure[1].nome", "C'è già una figura con questo nome."),
                Map.entry("figure[2].nome", "Indica il nome della figura."),
                Map.entry("figure[3].nome", "Usa al massimo 80 caratteri, senza caratteri speciali."),
                Map.entry("figure[4].nome", "Usa al massimo 80 caratteri, senza caratteri speciali."),
                Map.entry("figure[5].nome", "Indica il nome della figura."));
    }

    @Test
    @DisplayName("Identificativi dell'elenco in vigore, una volta sola; stato indicato; almeno una figura attiva")
    void identificativiEStato() {
        assertThat(errori(esistente(UUID.randomUUID(), "Sconosciuta", false),
                esistente(FigureDiProva.PSICOLOGO, "Psicologo", false),
                esistente(FigureDiProva.PSICOLOGO, "Psicologa", false),
                new FiguraRicevuta(null, "Educatore", null),
                null)).containsOnly(
                Map.entry("figure[0].id", "Questa figura non è più nell'elenco: ricarica le figure."),
                Map.entry("figure[2].id", "Questa figura compare due volte."),
                Map.entry("figure[3].attiva", "Indica se la figura si può scegliere."),
                Map.entry("figure[4]", "Indica nome e stato della figura."),
                Map.entry("figure", "Lascia attiva almeno una figura: senza, gli operatori non possono inviare la "
                        + "scheda."));
    }

    @Test
    @DisplayName("L'elenco c'è e ha al massimo 50 figure")
    void dimensione() {
        assertThat(catchThrowableOfType(DatiSchedaNonValidiException.class,
                () -> RegoleFigure.verifica(null, IN_VIGORE, Map.of(), () -> NUOVA)).campi())
                .containsOnlyKeys("figure");
        List<FiguraRicevuta> troppe = new ArrayList<>(IntStream.rangeClosed(1, 51)
                .mapToObj(numero -> new FiguraRicevuta(null, "Figura " + numero, true)).toList());
        assertThat(errori(troppe.toArray(FiguraRicevuta[]::new)))
                .containsExactly(Map.entry("figure", "Usa al massimo 50 figure professionali."));
    }

    @Test
    @DisplayName("Spazi Unicode, caratteri invisibili e accenti equivalenti non distinguono due figure")
    void nomeVisibileUnico() {
        var psicologo = esistente(FigureDiProva.PSICOLOGO, "Psicologo", true);
        for (String nome : List.of("Psicologo\u200B", "Psicologo\u00A0")) {
            assertThat(errori(psicologo, new FiguraRicevuta(null, nome, true))).containsKey("figure[1].nome");
        }
        var composta = esistente(FigureDiProva.PSICOLOGO, "Café", true);
        assertThat(errori(composta, new FiguraRicevuta(null, "Cafe\u0301", true))).containsKey("figure[1].nome");
        assertThat(verifica(Map.of(), new FiguraRicevuta(null, "Cafe\u0301\u00A0 sociale", true)))
                .extracting(FiguraProfessionale::nome).containsExactly("Café sociale");
    }
}
