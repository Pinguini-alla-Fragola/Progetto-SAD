package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.utenze.web.ContenutoAiuto.Pubblicazione;
import it.unina.picus.utenze.web.ContenutoAiuto.VoceAiuto;

/**
 * #425: le voci del menu Aiuto e le pagine che aprono. Il manuale è pubblicato con versione e data; le informative,
 * in attesa di approvazione, restano «In arrivo» senza indirizzo e senza pagina.
 */
@Tag("unit")
@DisplayName("#425 · Contenuti del menu Aiuto")
class ContenutoAiutoTest {

    @Test
    @DisplayName("Il menu elenca manuale, cookie policy e privacy policy, in quest'ordine")
    void vociNellOrdineDelMenu() {
        assertThat(ContenutoAiuto.VOCI).extracting(VoceAiuto::titolo)
            .containsExactly("Manuale d’uso", "Cookie policy", "Privacy policy");
    }

    @Test
    @DisplayName("Il manuale è un collegamento stabile con la sua versione")
    void manualePubblicato() {
        assertThat(ContenutoAiuto.VOCI.getFirst())
            .isEqualTo(new VoceAiuto("Manuale d’uso", true, "/aiuto/manuale", "1.2"));
    }

    @Test
    @DisplayName("Le informative in attesa di approvazione non hanno indirizzo né versione")
    void informativeInArrivo() {
        assertThat(ContenutoAiuto.VOCI.subList(1, 3)).containsExactly(
            new VoceAiuto("Cookie policy", false, "", ""),
            new VoceAiuto("Privacy policy", false, "", ""));
    }

    @Test
    @DisplayName("La pagina del manuale ha titolo, template, versione e data")
    void paginaDelManuale() {
        assertThat(ContenutoAiuto.pagina("manuale")).hasValueSatisfying(pagina -> {
            assertThat(pagina.titolo()).isEqualTo("Manuale d’uso");
            assertThat(pagina.vista()).isEqualTo("aiuto/manuale");
            assertThat(pagina.pubblicazione()).isEqualTo(new Pubblicazione("1.2", LocalDate.of(2026, 12, 7)));
            assertThat(pagina.pubblicazione().dataEstesa()).isEqualTo("7 dicembre 2026");
        });
    }

    @ParameterizedTest(name = "«{0}»")
    @ValueSource(strings = {"cookie-policy", "privacy-policy", "inesistente", "", "MANUALE", "manuale.html",
        "../login", "aiuto/manuale", "fragments/layout"})
    @DisplayName("Un contenuto in arrivo o un nome fuori elenco non ha pagina, né sceglie un template")
    void nessunaPagina(String nome) {
        assertThat(ContenutoAiuto.pagina(nome)).isEmpty();
    }

    @Test
    @DisplayName("Ogni voce pubblicata apre una pagina e il suo template esiste: nessun collegamento inattivo")
    void vociPubblicateRaggiungibili() {
        assertThat(ContenutoAiuto.VOCI).filteredOn(VoceAiuto::pubblicata).isNotEmpty().allSatisfy(voce -> {
            assertThat(voce.indirizzo()).matches("/aiuto/[a-z-]+");
            String nome = voce.indirizzo().substring("/aiuto/".length());
            assertThat(ContenutoAiuto.pagina(nome)).hasValueSatisfying(pagina -> {
                assertThat(pagina.titolo()).isEqualTo(voce.titolo());
                assertThat(pagina.pubblicazione().versione()).isEqualTo(voce.versione());
                assertThat(getClass().getResource("/templates/" + pagina.vista() + ".html")).isNotNull();
            });
        });
    }

    @Test
    @DisplayName("La data per esteso è in italiano, senza zeri davanti al giorno")
    void dataEstesa() {
        assertThat(new Pubblicazione("1.1", LocalDate.of(2027, 3, 1)).dataEstesa()).isEqualTo("1 marzo 2027");
    }
}
