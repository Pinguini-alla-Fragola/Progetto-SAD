package it.unina.picus.comunicazioni.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Il contenuto degli allegati si copia ai confini del dominio e non al suo interno. */
@Tag("unit")
@DisplayName("Copie del contenuto degli allegati")
class CopieAllegatiTest {

    private static final byte[] TESTO = "Testo sintetico di prova\n".getBytes(StandardCharsets.UTF_8);

    @Test
    @DisplayName("Il file ricevuto è copiato all'ingresso e restituito in copia")
    void copiaAiConfini() {
        byte[] originale = TESTO.clone();
        var allegato = new AllegatoRicevuto("nota.txt", originale);
        originale[0] = 'X';

        assertThat(allegato.contenuto()).isEqualTo(TESTO).isNotSameAs(allegato.contenutoCondiviso());
        allegato.contenuto()[0] = 'Y';
        assertThat(allegato.contenutoCondiviso()).isEqualTo(TESTO);
    }

    @Test
    @DisplayName("Rinominare e preparare l'allegato da salvare non copia il contenuto")
    void nessunaCopiaNelDominio() {
        var ricevuto = new AllegatoRicevuto("../nota.txt", TESTO);
        var rinominato = ricevuto.conNomeFile("nota.txt");
        var daSalvare = NuovoAllegato.da(UUID.randomUUID(), rinominato, TipoAllegato.TESTO);

        assertThat(rinominato.nomeFile()).isEqualTo("nota.txt");
        assertThat(rinominato.contenutoCondiviso()).isSameAs(ricevuto.contenutoCondiviso());
        assertThat(daSalvare.contenuto()).isEqualTo(TESTO);
        assertThat(daSalvare.nomeFile()).isEqualTo("nota.txt");
    }

    @Test
    @DisplayName("Il tipo ammesso dipende dal contenuto e dall'estensione")
    void tipoAmmesso() {
        assertThat(RegolaAllegati.tipoAmmesso(new AllegatoRicevuto("nota.txt", TESTO))).contains(TipoAllegato.TESTO);
        assertThat(RegolaAllegati.tipoAmmesso(new AllegatoRicevuto("nota.pdf", TESTO))).isEmpty();
        assertThat(RegolaAllegati.tipoAmmesso(new AllegatoRicevuto("dati.txt", new byte[] {0, 1, 2}))).isEmpty();
    }
}
