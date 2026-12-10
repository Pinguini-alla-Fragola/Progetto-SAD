package it.unina.picus.catalogo.api;

import static org.assertj.core.api.Assertions.assertThat;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("Letture in blocco predefinite della consultazione del Catalogo")
class ConsultazioneCatalogoApiTest {

    private final List<Object> letture = new ArrayList<>();

    private final ConsultazioneCatalogoApi catalogo = new ConsultazioneCatalogoApi() {
        @Override
        public List<Misura> elencoMisureAttive() {
            return List.of();
        }

        @Override
        public Optional<Misura> cercaMisura(long misuraId) {
            letture.add(misuraId);
            return misuraId == 99 ? Optional.empty() : Optional.of(new Misura(misuraId, null, misuraId != 2));
        }

        @Override
        public List<Comune> elencoComuni() {
            return List.of();
        }

        @Override
        public Set<Long> cercaMisurePerNome(String testo) {
            return Set.of();
        }

        @Override
        public Set<String> cercaComuniPerNome(String testo) {
            return Set.of();
        }

        @Override
        public Optional<Comune> cercaComune(String codice) {
            letture.add(codice);
            return "ignoto".equals(codice) ? Optional.empty() : Optional.of(new Comune(codice, codice.toUpperCase()));
        }
    };

    @Test
    @DisplayName("Le misure si leggono una volta per identificativo, comprese quelle non più attive")
    void cercaMisure() {
        Map<Long, Misura> trovate = catalogo.cercaMisure(Arrays.asList(1L, 2L, null, 1L, 99L));

        assertThat(trovate).containsOnlyKeys(1L, 2L);
        assertThat(trovate.get(2L).attiva()).as("la misura 2 non è più attiva ma si legge").isFalse();
        assertThat(letture).as("una lettura per identificativo distinto").containsExactly(1L, 2L, 99L);
    }

    @Test
    @DisplayName("I comuni si leggono una volta per codice e quelli sconosciuti restano assenti")
    void cercaComuni() {
        Map<String, Comune> trovati = catalogo.cercaComuni(Arrays.asList("napoli", null, "ignoto", "napoli"));

        assertThat(trovati).containsOnlyKeys("napoli");
        assertThat(trovati.get("napoli").nome()).isEqualTo("NAPOLI");
        assertThat(letture).as("una lettura per codice distinto").containsExactly("napoli", "ignoto");
    }
}
