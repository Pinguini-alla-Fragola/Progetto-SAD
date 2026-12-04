package it.unina.picus.monitoraggio.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.monitoraggio.api.DatiConteggiNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.BozzaCategorie.VoceRichiesta;

/** Regole della bozza di categorie verificate senza HTTP né database. */
@Tag("unit")
@DisplayName("Bozza di categorie")
class BozzaCategorieTest {

    @Test
    @DisplayName("I campi facoltativi assumono i valori predefiniti")
    void valoriPredefiniti() {
        var voci = BozzaCategorie.voci(List.of(new VoceRichiesta(null, "Persone àccolte", " ", null),
                new VoceRichiesta("MINORI", "Minori", "Under 18", 7)));

        assertThat(voci.get(0).codice()).matches("PERSONE_ACCOLTE_[0-9a-f]{12}");
        assertThat(voci.get(0).definizione()).isEqualTo("Persone àccolte");
        assertThat(voci.get(0).ordine()).isZero();
        assertThat(voci.get(1)).isEqualTo(new VoceCategoriaVersione("MINORI", "Minori", "Under 18", 7));
    }

    @Test
    @DisplayName("Ogni voce non valida è segnalata con la riga e il campo")
    void erroriPerRigaECampo() {
        var richieste = Arrays.asList(null, new VoceRichiesta("codice non valido", " ", "x".repeat(1001), -1));

        assertThatThrownBy(() -> BozzaCategorie.voci(richieste))
                .isInstanceOfSatisfying(DatiConteggiNonValidiException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("Dati della versione categorie non validi.");
                    assertThat(ex.campi()).containsOnlyKeys("voci[0]", "voci[1].codice", "voci[1].descrizione",
                            "voci[1].definizione", "voci[1].ordine");
                });
    }

    @Test
    @DisplayName("Una versione senza voci o con codici duplicati è rifiutata")
    void versioneNonValida() {
        var duplicati = BozzaCategorie.voci(List.of(new VoceRichiesta("A", "Prima", null, null),
                new VoceRichiesta("A", "Seconda", null, null)));

        assertThatThrownBy(() -> BozzaCategorie.verificaNuovaVersione("v 1", "", List.of()))
                .isInstanceOfSatisfying(DatiConteggiNonValidiException.class, ex -> assertThat(ex.campi())
                        .containsOnlyKeys("codiceVersione", "descrizione", "voci"));
        assertThatThrownBy(() -> BozzaCategorie.verificaModifica("Versione", duplicati))
                .isInstanceOfSatisfying(DatiConteggiNonValidiException.class, ex -> assertThat(ex.campi())
                        .containsOnlyKeys("voci[1].codice"));
    }

    @Test
    @DisplayName("Senza codice di versione se ne genera uno valido")
    void codiceVersioneGenerato() {
        assertThat(BozzaCategorie.codiceVersione(" ")).startsWith("v-");
        assertThat(BozzaCategorie.codiceVersione("2026-t2")).isEqualTo("2026-t2");
    }
}
