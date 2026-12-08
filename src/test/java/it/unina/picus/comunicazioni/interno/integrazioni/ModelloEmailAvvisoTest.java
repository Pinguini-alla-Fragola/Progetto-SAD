package it.unina.picus.comunicazioni.interno.integrazioni;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.shared.ModelloEmailLink.Contenuto;

/*
Email degli avvisi delle comunicazioni: testi approvati per comunicazione e promemoria, al primo invio e nel sollecito
a chi non ha letto, con la data d'invio all'ora di Roma. Nessun contenuto della comunicazione finisce nell'email.
*/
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

        assertEquals("Nuova comunicazione dal Banco", email.oggetto());
        assertEquals("""
                Il Banco ti ha inviato una comunicazione. Il testo e gli allegati si leggono solo in PICUS, dopo l’accesso.

                Leggi la comunicazione:
                https://picus.example.it/comunicazioni/3f2a9c1e

                Inviata: martedì 8 dicembre 2026, 10:30

                La lettura si conferma solo in PICUS, con «Confermo la lettura»: questa email non basta.

                --
                Email automatica di PICUS. Le risposte a questo indirizzo non vengono lette.
                """, email.testo());
        assertTrue(email.html().contains(">Hai una nuova comunicazione</h1>"));
        assertTrue(email.html().contains("Leggila in PICUS e conferma di averla letta."), "anteprima");
    }

    @Test
    @DisplayName("Nuovo promemoria: testi al maschile, «Inviato»")
    void nuovoPromemoria() {
        Contenuto email = ModelloEmailAvviso.per(GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.INVIO,
                OTTO_DICEMBRE, LINK);

        assertEquals("Nuovo promemoria dal Banco", email.oggetto());
        assertTrue(email.testo().startsWith("Il Banco ti ha inviato un promemoria. Si legge solo in PICUS, dopo "
                + "l’accesso.\n\nLeggi il promemoria:\n" + LINK + "\n"), email.testo());
        assertTrue(email.testo().contains("Inviato: martedì 8 dicembre 2026, 10:30\n"));
        assertTrue(email.html().contains(">Hai un nuovo promemoria</h1>"));
        assertTrue(email.html().contains("Leggilo in PICUS e conferma di averlo letto."));
    }

    @Test
    @DisplayName("Sollecito di una comunicazione: la data d'invio è nell'oggetto")
    void sollecitoComunicazione() {
        Contenuto email = ModelloEmailAvviso.per(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.SOLLECITO,
                TRE_DICEMBRE, LINK);

        assertEquals("Da leggere: comunicazione del Banco del 3 dicembre", email.oggetto());
        assertTrue(email.testo().startsWith("Il Banco ti ricorda una comunicazione che non hai ancora confermato di "
                + "aver letto.\n\nLeggi la comunicazione:\n"), email.testo());
        assertTrue(email.testo().contains("Inviata: giovedì 3 dicembre 2026, 10:30\n"));
        assertTrue(email.html().contains(">Hai una comunicazione da leggere</h1>"));
        assertTrue(email.html().contains("Non hai ancora confermato di averla letta."));
    }

    @Test
    @DisplayName("Sollecito di un promemoria")
    void sollecitoPromemoria() {
        Contenuto email = ModelloEmailAvviso.per(GenereComunicazione.PROMEMORIA, MotivoAvvisoEmail.SOLLECITO,
                TRE_DICEMBRE, LINK);

        assertEquals("Da leggere: promemoria del Banco del 3 dicembre", email.oggetto());
        assertTrue(email.testo().startsWith("Il Banco ti ricorda un promemoria che non hai ancora confermato di "
                + "aver letto.\n\nLeggi il promemoria:\n"), email.testo());
        assertTrue(email.testo().contains("Inviato: giovedì 3 dicembre 2026, 10:30\n"));
        assertTrue(email.html().contains(">Hai un promemoria da leggere</h1>"));
        assertTrue(email.html().contains("Non hai ancora confermato di averlo letto."));
    }

    @Test
    @DisplayName("La data è quella di Roma, anche dopo la mezzanotte UTC e con l'ora legale")
    void oraDiRoma() {
        Contenuto dopoMezzanotte = ModelloEmailAvviso.per(GenereComunicazione.COMUNICAZIONE,
                MotivoAvvisoEmail.SOLLECITO, Instant.parse("2026-12-03T23:30:00Z"), LINK);
        assertEquals("Da leggere: comunicazione del Banco del 4 dicembre", dopoMezzanotte.oggetto());
        assertTrue(dopoMezzanotte.testo().contains("Inviata: venerdì 4 dicembre 2026, 00:30\n"));

        Contenuto estate = ModelloEmailAvviso.per(GenereComunicazione.COMUNICAZIONE, MotivoAvvisoEmail.INVIO,
                Instant.parse("2026-07-01T06:05:00Z"), LINK);
        assertTrue(estate.testo().contains("Inviata: mercoledì 1 luglio 2026, 08:05\n"), estate.testo());
    }
}
