package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
@DisplayName("Lettura del CSV delle OPT")
class LettoreCsvOptTest {

    /** Prima riga del file oltre il limite dell'intestazione: un solo carattere in più basta. */
    private static final String INTESTAZIONE_TROPPO_LUNGA =
            "codice_struttura," + "x".repeat(RilevatoreSeparatoreCsv.MASSIMO_INTESTAZIONE) + "\n";

    @Test
    void conservaIlFormatoConVirgolaSeUnaColonnaFacoltativaContieneUnPuntoEVirgola() {
        String csv = "note;facoltative,codice_struttura,nome_opt,comune,email\n"
                + "nota,OPT-01,Organizzazione di prova,napoli,opt@example.invalid\n";

        var righe = LettoreCsvOpt.leggi(csv(csv));

        assertThat(righe).singleElement().satisfies(riga -> assertThat(riga.errori()).isEmpty());
    }

    @Test
    void leggeIlModelloConPuntoEVirgolaECampiTraVirgolette() {
        String csv = "﻿codice_struttura;nome_opt;comune;email\r\n"
                + "OPT-01;\"Organizzazione; di prova\";063049;opt@example.invalid\r\n";

        var righe = LettoreCsvOpt.leggi(csv(csv));

        assertThat(righe).singleElement().satisfies(riga -> {
            assertThat(riga.errori()).isEmpty();
            assertThat(riga.numero()).as("numero di riga").isEqualTo(2);
            assertThat(riga.dati()).extracting(d -> d.nome(), d -> d.comuneCodice())
                    .containsExactly("Organizzazione; di prova", "063049");
        });
    }

    @Test
    void rifiutaUnaPrimaRigaTroppoLungaSenzaLeggereIlResto() {
        var file = csv(INTESTAZIONE_TROPPO_LUNGA);

        assertThatThrownBy(() -> LettoreCsvOpt.leggi(file))
                .isInstanceOf(CsvOptNonValidoException.class)
                .hasMessage("L'intestazione del file è troppo lunga.");
    }

    @Test
    void accettaMilleRigheERifiutaLaSuccessiva() {
        String mille = "codice_struttura,nome_opt,comune,email\n"
                + "OPT,Organizzazione di prova,napoli,opt@example.invalid\n".repeat(TracciatoCsv.MASSIMO_RIGHE);

        assertThat(LettoreCsvOpt.leggi(csv(mille))).hasSize(1000);
        ByteArrayInputStream unaInPiu = csv(mille + "OPT,Organizzazione di prova,napoli,opt@example.invalid\n");
        assertThatThrownBy(() -> LettoreCsvOpt.leggi(unaInPiu)).isInstanceOf(CsvOptNonValidoException.class)
                .hasMessage("Il file ha più di 1.000 righe: dividilo in più file.");
    }

    private static ByteArrayInputStream csv(String testo) {
        return new ByteArrayInputStream(testo.getBytes(StandardCharsets.UTF_8));
    }
}
