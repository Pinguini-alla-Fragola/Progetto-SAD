package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;

/** Codice di sicurezza e scadenza delle carte di pagamento nella descrizione oscurata. */
@Tag("unit")
@DisplayName("Dati della carta")
class DatiDellaCartaTest {

    private static Testo testo(String valore) {
        return new Testo(valore);
    }

    private static DatoPersonale carta() {
        return new DatoPersonale(CategoriaDatoPersonale.CARTA_DI_PAGAMENTO, "[CREDITCARDNUMBER_1]");
    }

    private static String soloFormati(String descrizione) {
        return DescrizioneOscurata.componi(List.of(testo(descrizione)));
    }

    @Test
    @DisplayName("Caso segnalato: numero oscurato dal modello, scadenza e CVC dal controllo sui formati")
    void casoSegnalato() {
        var frammenti = List.of(
                testo("La mia carta di credito ha queste coordinate, per favore rubatemi tutto: "), carta(),
                testo(", scadenza 12/30 e cvc 223. Sono "),
                new DatoPersonale(CategoriaDatoPersonale.PERSONA, "[FULLNAME_1]"), testo("."));

        assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo(
                "La mia carta di credito ha queste coordinate, per favore rubatemi tutto: [Carta di pagamento 1], "
                        + "scadenza [Scadenza carta 1] e cvc [Codice di sicurezza 1]. Sono [Persona 1].");
    }

    @Nested
    @DisplayName("Codice di sicurezza")
    class CodiceDiSicurezza {

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
            "CVV 123|CVV [Codice di sicurezza 1]",
            "cvv2: 4567.|cvv2: [Codice di sicurezza 1].",
            "CVC2=321|CVC2=[Codice di sicurezza 1]",
            "Cvc 223 sul retro|Cvc [Codice di sicurezza 1] sul retro",
            "il codice di sicurezza è 987|il codice di sicurezza è [Codice di sicurezza 1]",
            "codice di verifica della carta: 456|codice di verifica della carta: [Codice di sicurezza 1]",
            "CVV/CVC 123|CVV/CVC [Codice di sicurezza 1]",
            "CVV (sul retro) 123|CVV (sul retro) [Codice di sicurezza 1]",
            "cvv223|cvv[Codice di sicurezza 1]",
            "Security code 1234|Security code [Codice di sicurezza 1]",
            "CVV (3 cifre): 987|CVV (3 cifre): [Codice di sicurezza 1]",
            "codice di sicurezza (3 o 4 cifre sul retro) 4321|"
                    + "codice di sicurezza (3 o 4 cifre sul retro) [Codice di sicurezza 1]",
            "CVC (4): 1234|CVC (4): [Codice di sicurezza 1]",
            "il CVV di 3 cifre è 987|il CVV di 3 cifre è [Codice di sicurezza 1]",
            "cvv 123, ripetuto CVV 123, altro cvc 456|"
                    + "cvv [Codice di sicurezza 1], ripetuto CVV [Codice di sicurezza 1], "
                    + "altro cvc [Codice di sicurezza 2]",
        })
        @DisplayName("Il codice accanto al suo nome è sostituito")
        void sostituisce(String descrizione, String attesa) {
            assertThat(soloFormati(descrizione)).isEqualTo(attesa);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
            "Servono 123 euro per la carta di credito",
            "cvv 12345",
            "cvv 12",
            "CVV non lo ricordo, abito al civico 123",
            "Il CVV non lo ho. Siamo in 4 e paghiamo 150 euro",
            "Abbiamo cvvx 123",
            "CVV (3 cifre) non disponibile, appuntamento il 15/12/2026 per 150 euro",
            "CVV (3 cifre); spesa di 150 euro",
            "CVV (12 cifre): 987",
        })
        @DisplayName("Numeri senza il nome del codice, o di lunghezza sbagliata, restano in chiaro")
        void lasciaInChiaro(String descrizione) {
            assertThat(soloFormati(descrizione)).isEqualTo(descrizione);
        }

        @Test
        @DisplayName("Lunghezza tra parentesi accanto a una carta, con data e importo che restano leggibili")
        void lunghezzaAccantoAUnaCarta() {
            var frammenti = List.of(carta(), testo(", CVV (3 cifre): 987, spesa di 150 euro il 15/12/2026"));

            assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo(
                    "[Carta di pagamento 1], CVV (3 cifre): [Codice di sicurezza 1], spesa di 150 euro il 15/12/2026");
        }
    }

    @Nested
    @DisplayName("Scadenza")
    class Scadenza {

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
            "Carta di credito, scadenza 12/30|Carta di credito, scadenza [Scadenza carta 1]",
            "bancomat scad. 01/2031|bancomat scad. [Scadenza carta 1]",
            "postepay valida fino al 8/27.|postepay valida fino al [Scadenza carta 1].",
            "Visa exp 12-29|Visa exp [Scadenza carta 1]",
            "cvv 123, scade il 12 / 30|cvv [Codice di sicurezza 1], scade il [Scadenza carta 1]",
            "Mastercard, data di scadenza: 05/28|Mastercard, data di scadenza: [Scadenza carta 1]",
        })
        @DisplayName("Con il contesto di una carta la scadenza è sostituita")
        void conIlContestoDiUnaCarta(String descrizione, String attesa) {
            assertThat(soloFormati(descrizione)).isEqualTo(attesa);
        }

        @Test
        @DisplayName("Nome e valore su righe diverse")
        void aCapo() {
            assertThat(soloFormati("Amex\nScadenza:\n12/30\nCVV:\n123"))
                    .isEqualTo("Amex\nScadenza:\n[Scadenza carta 1]\nCVV:\n[Codice di sicurezza 1]");
        }

        @Test
        @DisplayName("Il numero oscurato dal modello basta come contesto")
        void contestoDalModello() {
            var frammenti = List.of(testo("La mia carta "), carta(), testo(" scade 11/29"));

            assertThat(DescrizioneOscurata.componi(frammenti))
                    .isEqualTo("La mia carta [Carta di pagamento 1] scade [Scadenza carta 1]");
        }

        @Test
        @DisplayName("Subito dopo il numero, anche senza parole: scadenza e codice di seguito")
        void subitoDopoIlNumero() {
            var frammenti = List.of(testo("Carta "), carta(), testo(" 12/26 123 per la spesa"));

            assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo(
                    "Carta [Carta di pagamento 1] [Scadenza carta 1] [Codice di sicurezza 1] per la spesa");
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            " 12/30-987| [Scadenza carta 1]-[Codice di sicurezza 1]",
            ", 12-30 987.|, [Scadenza carta 1] [Codice di sicurezza 1].",
            " 12/30/987| [Scadenza carta 1]/[Codice di sicurezza 1]",
            " 12/2030 - 1234| [Scadenza carta 1] - [Codice di sicurezza 1]",
            " 12/30/9876| [Scadenza carta 1]/[Codice di sicurezza 1]",
            " 12-30-9876| [Scadenza carta 1]-[Codice di sicurezza 1]",
            " 12/10/9876| [Scadenza carta 1]/[Codice di sicurezza 1]",
        })
        @DisplayName("Subito dopo il numero, scadenza e codice con vari separatori")
        void separatoriDopoIlNumero(String dopo, String attesa) {
            assertThat(DescrizioneOscurata.componi(List.of(carta(), testo(dopo))))
                    .isEqualTo("[Carta di pagamento 1]" + attesa);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
            " 12/10/2026 per l'appuntamento", " 12-10-26", " 05/12/2026-987", " 12.10.2026", " 15/12/2030",
            " 01/01/1999",
        })
        @DisplayName("Subito dopo il numero, una data completa resta in chiaro")
        void dataCompletaDopoIlNumero(String dopo) {
            assertThat(DescrizioneOscurata.componi(List.of(carta(), testo(dopo))))
                    .isEqualTo("[Carta di pagamento 1]" + dopo);
        }

        @Test
        @DisplayName("Subito dopo il numero, la sola scadenza")
        void soloScadenzaDopoIlNumero() {
            var frammenti = List.of(carta(), testo(", 12/2026."));

            assertThat(DescrizioneOscurata.componi(frammenti))
                    .isEqualTo("[Carta di pagamento 1], [Scadenza carta 1].");
        }

        @Test
        @DisplayName("Testi consecutivi si controllano insieme")
        void testiConsecutivi() {
            var frammenti = List.of(testo("Carta di credito, scadenza "), testo("12/30 e cvc "), testo("223"));

            assertThat(DescrizioneOscurata.componi(frammenti))
                    .isEqualTo("Carta di credito, scadenza [Scadenza carta 1] e cvc [Codice di sicurezza 1]");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
            "La bolletta ha scadenza 10/12",
            "Carta d'identità con scadenza 12/2030",
            "Carta di credito: scadenza 15/12/2026",
            "Carta di credito: scadenza 10/12/2026",
            "Carta di credito: scadenza 15/12/2030",
            "Carta di credito: scadenza 13/30",
            "Carta di credito: appuntamento 12/30",
            "Il maestro ha scadenza 12/30",
        })
        @DisplayName("Senza il contesto di una carta, o con una data non di scadenza, il testo resta in chiaro")
        void lasciaInChiaro(String descrizione) {
            assertThat(soloFormati(descrizione)).isEqualTo(descrizione);
        }

        @Test
        @DisplayName("Dopo il numero un importo resta leggibile")
        void importoDopoIlNumero() {
            var frammenti = List.of(carta(), testo(" 150 euro al mese"));

            assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo("[Carta di pagamento 1] 150 euro al mese");
        }
    }

    @Test
    @DisplayName("I controlli sui formati valgono anche intorno ai dati della carta")
    void conGliAltriFormati() {
        assertThat(soloFormati("cvv 123, tel. 333 1234567, mario.rossi@example.it"))
                .isEqualTo("cvv [Codice di sicurezza 1], tel. [Telefono 1], [Email 1]");
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
    @DisplayName("Un testo lungo con molte parole chiave e cifre resta veloce")
    void testoLungo() {
        String descrizione = "carta di credito " + "scadenza cvv ".repeat(400) + "1".repeat(2000) + "/".repeat(500);

        assertThat(soloFormati(descrizione)).isEqualTo(descrizione);
    }
}
