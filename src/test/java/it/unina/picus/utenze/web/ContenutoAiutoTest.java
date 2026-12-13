package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.web.ContenutoAiuto.PaginaAiuto;
import it.unina.picus.utenze.web.ContenutoAiuto.Pubblicazione;
import it.unina.picus.utenze.web.ContenutoAiuto.VoceAiuto;

/** #425: voci del menu Aiuto, indirizzi stabili e date di aggiornamento dei testi. */
@Tag("unit")
@DisplayName("#425 · Contenuti del menu Aiuto")
class ContenutoAiutoTest {

    @Test
    @DisplayName("In demo il menu collega in ordine il manuale e le due informative")
    void vociNellOrdineDelMenu() {
        assertThat(ContenutoAiuto.voci(true)).containsExactly(
            new VoceAiuto("Manuale d’uso", true, "/aiuto/manuale"),
            new VoceAiuto("Cookie policy", true, "/aiuto/cookie-policy"),
            new VoceAiuto("Privacy policy", true, "/aiuto/privacy-policy"));
    }

    @Test
    @DisplayName("Fuori dalla demo il manuale rimane disponibile e le informative non hanno indirizzo né pagina")
    void informativeInArrivo() {
        assertThat(ContenutoAiuto.voci(false)).containsExactly(
            new VoceAiuto("Manuale d’uso", true, "/aiuto/manuale"),
            new VoceAiuto("Cookie policy", false, ""),
            new VoceAiuto("Privacy policy", false, ""));
        assertThat(ContenutoAiuto.pagina("manuale", false)).isPresent();
        assertThat(ContenutoAiuto.pagina("cookie-policy", false)).isEmpty();
        assertThat(ContenutoAiuto.pagina("privacy-policy", false)).isEmpty();
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource({"manuale, Manuale d’uso, 2026-12-13", "cookie-policy, Cookie policy, 2026-12-13",
        "privacy-policy, Privacy policy, 2026-12-13"})
    @DisplayName("Ogni pagina ha il proprio titolo, il template omonimo e la data di aggiornamento")
    void paginaDelMenu(String nome, String titolo, LocalDate data) {
        assertThat(ContenutoAiuto.pagina(nome, true)).contains(
            new PaginaAiuto(titolo, "aiuto/" + nome, new Pubblicazione(data)));
    }

    @ParameterizedTest(name = "«{0}»")
    @ValueSource(strings = {"inesistente", "", "MANUALE", "manuale.html", "privacy-policy.html",
        "../login", "aiuto/manuale", "fragments/layout"})
    @DisplayName("Un nome fuori elenco non ha pagina e non può scegliere un template")
    void nessunaPagina(String nome) {
        assertThat(ContenutoAiuto.pagina(nome, true)).isEmpty();
    }

    @Test
    @DisplayName("Ogni voce pubblicata apre una pagina e il suo template esiste: nessun collegamento inattivo")
    void vociPubblicateRaggiungibili() {
        assertThat(ContenutoAiuto.voci(true)).filteredOn(VoceAiuto::pubblicata).isNotEmpty().allSatisfy(voce -> {
            assertThat(voce.indirizzo()).as("indirizzo della voce").matches("/aiuto/[a-z-]+");
            String nome = voce.indirizzo().substring("/aiuto/".length());
            assertThat(ContenutoAiuto.pagina(nome, true)).hasValueSatisfying(pagina -> {
                assertThat(pagina.titolo()).as("titolo della pagina").isEqualTo(voce.titolo());
                assertThat(getClass().getResource("/templates/" + pagina.vista() + ".html")).as("template")
                        .isNotNull();
            });
        });
    }

    @Test
    @DisplayName("La data per esteso è in italiano, senza zeri davanti al giorno")
    void dataEstesa() {
        assertThat(new Pubblicazione(LocalDate.of(2027, 3, 1)).dataEstesa()).isEqualTo("1 marzo 2027");
    }
}
