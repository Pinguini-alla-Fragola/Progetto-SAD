package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class LettoreCsvOptTest {
    @Test
    void conservaIlFormatoConVirgolaSeUnaColonnaFacoltativaContieneUnPuntoEVirgola() {
        String csv = "note;facoltative,codice_struttura,nome_opt,comune,codice_fiscale,email\n"
                + "nota,OPT-01,Organizzazione di prova,napoli,12345678901,opt@example.invalid\n";

        var righe = LettoreCsvOpt.leggi(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));

        assertThat(righe).singleElement().satisfies(riga -> assertThat(riga.errori()).isEmpty());
    }

    @Test
    void leggeIlModelloConPuntoEVirgolaECampiTraVirgolette() {
        String csv = "\uFEFFcodice_struttura;nome_opt;comune;codice_fiscale;email\r\n"
                + "OPT-01;\"Organizzazione; di prova\";063049;12345678901;opt@example.invalid\r\n";

        var righe = LettoreCsvOpt.leggi(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));

        assertThat(righe).singleElement().satisfies(riga -> {
            assertThat(riga.numero()).isEqualTo(2);
            assertThat(riga.dati().nome()).isEqualTo("Organizzazione; di prova");
            assertThat(riga.dati().comuneCodice()).isEqualTo("063049");
            assertThat(riga.errori()).isEmpty();
        });
    }

    @Test
    void rifiutaUnaPrimaRigaTroppoLungaSenzaLeggereIlResto() {
        String intestazione = "codice_struttura," + "x".repeat(70 * 1024) + "\n";
        var file = new ByteArrayInputStream(intestazione.getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> LettoreCsvOpt.leggi(file))
                .isInstanceOf(CsvOptNonValidoException.class)
                .hasMessage("L'intestazione del file è troppo lunga.");
    }
}
