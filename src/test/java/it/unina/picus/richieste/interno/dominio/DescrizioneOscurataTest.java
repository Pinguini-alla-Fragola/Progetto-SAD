package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;

/** #257: composizione della descrizione oscurata, controlli sui formati e coerenza della scomposizione. */
@Tag("unit")
@DisplayName("Descrizione oscurata")
class DescrizioneOscurataTest {

    private static Testo testo(String valore) {
        return new Testo(valore);
    }

    private static DatoPersonale persona(String riferimento) {
        return new DatoPersonale(CategoriaDatoPersonale.PERSONA, riferimento);
    }

    private static String soloFormati(String descrizione) {
        return DescrizioneOscurata.componi(List.of(testo(descrizione)));
    }

    @Nested
    @DisplayName("Composizione")
    class Composizione {

        @Test
        @DisplayName("Criterio della storia: il nome diventa un segnaposto e il resto resta leggibile")
        void esempioDellaStoria() {
            var frammenti = List.of(testo("La misura serve a "), persona("[FULLNAME_1]"), testo(" per il trasporto"));

            assertThat(DescrizioneOscurata.componi(frammenti))
                    .isEqualTo("La misura serve a [Persona 1] per il trasporto");
        }

        @Test
        @DisplayName("Più entità: numeri per categoria nell'ordine, stesso valore stesso numero")
        void piuEntita() {
            var frammenti = List.of(persona("A"), testo(" e "), persona("B"), testo(" abitano in "),
                    new DatoPersonale(CategoriaDatoPersonale.INDIRIZZO, "V"), testo("; ha chiamato "), persona("A"),
                    testo(" dal "), new DatoPersonale(CategoriaDatoPersonale.TELEFONO, "T"), testo("."));

            assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo(
                    "[Persona 1] e [Persona 2] abitano in [Indirizzo 1]; ha chiamato [Persona 1] dal [Telefono 1].");
        }

        @Test
        @DisplayName("Un tipo sconosciuto al modello si sostituisce comunque")
        void tipoSconosciuto() {
            var frammenti = List.of(testo("Valore "), new DatoPersonale(CategoriaDatoPersonale.ALTRO, "X"));

            assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo("Valore [Dato personale 1]");
        }

        @Test
        @DisplayName("Senza dati personali il testo resta invariato, a capo compresi")
        void invariata() {
            String descrizione = "Accompagnamento ai servizi del territorio.\nServe entro il 12/03/2027, 150 euro.";

            assertThat(soloFormati(descrizione)).isEqualTo(descrizione);
        }

        @Test
        @DisplayName("I segnaposto del modello e quelli dei formati condividono la numerazione per categoria")
        void numerazioneCondivisa() {
            var frammenti = List.of(new DatoPersonale(CategoriaDatoPersonale.TELEFONO, "[TELEPHONENUM_1]"),
                    testo(" oppure 333 765 4321"));

            assertThat(DescrizioneOscurata.componi(frammenti)).isEqualTo("[Telefono 1] oppure [Telefono 2]");
        }
    }

    @Nested
    @DisplayName("Controlli sui formati")
    class Formati {

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
            "Scrivere a mario.rossi@example.it per info|Scrivere a [Email 1] per info",
            "CF RSSMRA85H12F205Y, ripetuto rssmra85h12f205y|CF [Codice fiscale 1], ripetuto [Codice fiscale 1]",
            "CF omocodico RSSMRA85H12F2LSY.|CF omocodico [Codice fiscale 1].",
            "IBAN IT60X0542811101000000123456 per il rimborso|IBAN [IBAN 1] per il rimborso",
            "IBAN IT60 X054 2811 1010 0000 0123 456 PER IL RIMBORSO|IBAN [IBAN 1] PER IL RIMBORSO",
            "Cell. 333 1234567 o +39 333-123-4567|Cell. [Telefono 1] o [Telefono 2]",
            "Fisso 081 5551234, ufficio 0812345678|Fisso [Telefono 1], ufficio [Telefono 2]",
        })
        @DisplayName("Email, codici fiscali, IBAN e telefoni sono sostituiti")
        void sostituisce(String descrizione, String attesa) {
            assertThat(soloFormati(descrizione)).isEqualTo(attesa);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
            "Appuntamento il 05.12.2026 alle 10.30",
            "Data 2026-12-05, protocollo 1234/2024",
            "Importo 1.250,00 euro per 3 persone, CAP 80100",
            "Codice misura M01 nel comune 063049",
            "Parola lunghissima precipitevolissimevolmente",
            "Segnaposto già presente [Persona 1]",
        })
        @DisplayName("Date, importi, codici e segnaposto restano in chiaro")
        void lasciaInChiaro(String descrizione) {
            assertThat(soloFormati(descrizione)).isEqualTo(descrizione);
        }

        @Test
        @DisplayName("Un testo lungo con molte cifre resta veloce")
        void testoLungo() {
            String descrizione = "1".repeat(500) + "a".repeat(500);

            assertThat(soloFormati(descrizione)).isEqualTo(descrizione);
        }
    }

    @Nested
    @DisplayName("Coerenza con il testo originale")
    class Coerenza {

        private static final String ORIGINALE = "La misura serve a Mario Rossi per il trasporto";

        @ParameterizedTest(name = "{0}")
        @MethodSource("scomposizioniCoerenti")
        @DisplayName("Accetta la scomposizione che conserva il testo, anche con dati adiacenti o testi consecutivi")
        void coerente(String caso, String originale, List<FrammentoDescrizione> frammenti) {
            assertThat(DescrizioneOscurata.conservaIlTesto(originale, frammenti)).isTrue();
        }

        static Stream<Arguments> scomposizioniCoerenti() {
            return Stream.of(
                    Arguments.of("testo, dato e testo", ORIGINALE,
                            List.of(testo("La misura serve a "), persona("p"), testo(" per il trasporto"))),
                    Arguments.of("solo testo", ORIGINALE, List.of(testo(ORIGINALE))),
                    Arguments.of("solo un dato", ORIGINALE, List.of(persona("p"))),
                    // il testo finale chiude la descrizione anche se compare già dentro il dato
                    Arguments.of("testo finale dentro il dato", "email mario.rossi@example.it.",
                            List.of(testo("email "), persona("e"), testo("."))),
                    Arguments.of("testo ripetuto dentro il dato", "Scrivi a Anna, Anna",
                            List.of(testo("Scrivi a "), persona("a"), testo(", "), persona("a"))),
                    Arguments.of("dati adiacenti di un carattere ciascuno", "Tel AB",
                            List.of(testo("Tel "), persona("a"), persona("b"))),
                    Arguments.of("parti di testo consecutive", ORIGINALE, List.of(testo("La misura "),
                            testo("serve a "), persona("p"), testo(" per il "), testo("trasporto"))));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("scomposizioniIncoerenti")
        @DisplayName("Rifiuta testo inventato, parti mancanti, buchi, dati vuoti e dati adiacenti senza caratteri")
        void incoerente(String caso, String originale, List<FrammentoDescrizione> frammenti) {
            assertThat(DescrizioneOscurata.conservaIlTesto(originale, frammenti)).isFalse();
        }

        static Stream<Arguments> scomposizioniIncoerenti() {
            return Stream.of(
                    Arguments.of("dato adiacente senza caratteri", "Tel A",
                            List.of(testo("Tel "), persona("a"), persona("b"))),
                    Arguments.of("testo inventato", ORIGINALE, List.of(testo("Testo inventato"))),
                    Arguments.of("nessun frammento", ORIGINALE, List.of()),
                    Arguments.of("parte finale mancante", ORIGINALE, List.of(testo("La misura serve a "))),
                    Arguments.of("buco senza dato", ORIGINALE,
                            List.of(testo("La misura serve a "), testo(" per il trasporto"))),
                    Arguments.of("dato vuoto", ORIGINALE,
                            List.of(testo("La misura serve a Mario Rossi"), persona("p"), testo(" per il trasporto"))),
                    Arguments.of("ordine sbagliato", ORIGINALE,
                            List.of(testo(" per il trasporto"), persona("p"), testo("La misura serve a "))));
        }
    }

    @Test
    @DisplayName("toString dei frammenti non riporta mai il contenuto")
    void toStringSenzaContenuto() {
        assertThat(testo("Mario Rossi").toString()).as("riporta solo la lunghezza").doesNotContain("Mario")
                .contains("11");
        assertThat(persona("RSSMRA85H12F205Y").toString()).doesNotContain("RSSMRA");
    }
}
