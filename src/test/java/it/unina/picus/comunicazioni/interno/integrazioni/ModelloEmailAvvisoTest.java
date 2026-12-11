package it.unina.picus.comunicazioni.interno.integrazioni;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;

/*
Email degli avvisi delle comunicazioni: testi approvati per comunicazione e promemoria, al primo invio e nel sollecito
a chi non ha letto, con la data d'invio all'ora di Roma. Nessun contenuto della comunicazione finisce nell'email.
*/
@Tag("unit")
@DisplayName("Testi delle email di avviso delle comunicazioni")
class ModelloEmailAvvisoTest {

    private static final String LINK = "https://picus.example.it/comunicazioni/3f2a9c1e";
    private static final Instant OTTO_DICEMBRE = Instant.parse("2026-12-08T09:30:00Z");
    private static final Instant TRE_DICEMBRE = Instant.parse("2026-12-03T09:30:00Z");

    @Test
    @DisplayName("Nuova comunicazione: oggetto, frase, data d'invio, pulsante e nota sulla conferma")
    void nuovaComunicazione() {
        Contenuto email = ModelloEmailAvviso.per(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO,
                OTTO_DICEMBRE, LINK);

        assertThat(email.oggetto()).isEqualTo("Nuova comunicazione dal Banco");
        assertThat(email.testo()).isEqualTo("""
                Il Banco ti ha inviato una comunicazione. Il testo e gli allegati si leggono solo in PICUS, \
                dopo l’accesso.

                Leggi la comunicazione:
                https://picus.example.it/comunicazioni/3f2a9c1e

                Inviata: martedì 8 dicembre 2026, 10:30

                La lettura si conferma solo in PICUS, con «Confermo la lettura»: questa email non basta.

                --
                Email automatica di PICUS. Le risposte a questo indirizzo non vengono lette.
                """);
        assertThat(email.html()).as("titolo e anteprima")
                .contains(">Hai una nuova comunicazione</h1>", "Leggila in PICUS e conferma di averla letta.");
    }

    static Stream<Arguments> altriAvvisi() {
        return Stream.of(
                Arguments.of(GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.INVIO, OTTO_DICEMBRE,
                        "Nuovo promemoria dal Banco",
                        "Il Banco ti ha inviato un promemoria. Si legge solo in PICUS, dopo l’accesso.\n\n"
                                + "Leggi il promemoria:\n" + LINK + "\n",
                        "Inviato: martedì 8 dicembre 2026, 10:30\n",
                        ">Hai un nuovo promemoria</h1>", "Leggilo in PICUS e conferma di averlo letto."),
                Arguments.of(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.SOLLECITO, TRE_DICEMBRE,
                        "Da leggere: comunicazione del Banco del 3 dicembre",
                        "Il Banco ti ricorda una comunicazione che non hai ancora confermato di aver letto.\n\n"
                                + "Leggi la comunicazione:\n",
                        "Inviata: giovedì 3 dicembre 2026, 10:30\n",
                        ">Hai una comunicazione da leggere</h1>", "Non hai ancora confermato di averla letta."),
                Arguments.of(GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.SOLLECITO, TRE_DICEMBRE,
                        "Da leggere: promemoria del Banco del 3 dicembre",
                        "Il Banco ti ricorda un promemoria che non hai ancora confermato di aver letto.\n\n"
                                + "Leggi il promemoria:\n",
                        "Inviato: giovedì 3 dicembre 2026, 10:30\n",
                        ">Hai un promemoria da leggere</h1>", "Non hai ancora confermato di averlo letto."));
    }

    @ParameterizedTest(name = "{0} con motivo {1}: «{3}»")
    @MethodSource("altriAvvisi")
    @DisplayName("Nuovo promemoria e solleciti: oggetto, frase iniziale, data d'invio e testi della pagina HTML")
    void altriAvvisi(GenereComunicazione genere, MotivoAvvisoEmail motivo, Instant inviata, String oggetto,
            String inizio, String data, String titolo, String anteprima) {
        Contenuto email = ModelloEmailAvviso.per(genere, motivo, inviata, LINK);

        assertThat(email.oggetto()).isEqualTo(oggetto);
        assertThat(email.testo()).startsWith(inizio).contains(data);
        assertThat(email.html()).contains(titolo, anteprima);
    }

    @Test
    @DisplayName("La data è quella di Roma, anche dopo la mezzanotte UTC e con l'ora legale")
    void oraDiRoma() {
        Contenuto dopoMezzanotte = ModelloEmailAvviso.per(GenereComunicazione.COMUNICAZIONE,
                MotivoAvvisoEmail.SOLLECITO, Instant.parse("2026-12-03T23:30:00Z"), LINK);
        Contenuto estate = ModelloEmailAvviso.per(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO,
                Instant.parse("2026-07-01T06:05:00Z"), LINK);

        assertThat(dopoMezzanotte.oggetto()).isEqualTo("Da leggere: comunicazione del Banco del 4 dicembre");
        assertThat(dopoMezzanotte.testo()).contains("Inviata: venerdì 4 dicembre 2026, 00:30\n");
        assertThat(estate.testo()).as("ora legale").contains("Inviata: mercoledì 1 luglio 2026, 08:05\n");
    }
}
