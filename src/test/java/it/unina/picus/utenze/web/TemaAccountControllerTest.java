package it.unina.picus.utenze.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import it.unina.picus.shared.ErroreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import it.unina.picus.utenze.web.TemaAccountController.CorpoTema;
import it.unina.picus.utenze.web.TemaAccountController.SceltaNonDisponibileException;
import it.unina.picus.utenze.web.TemaAccountController.TemaAccount;

/**
 * Test di unità della #381 sul controller di tema e aspetto (story #378, criterio 4; criterio di completamento 2
 * della #381).
 *
 * Il servizio delle preferenze è un mock e l'identità è quella che il server ricava dalla sessione: si verifica che
 * lettura e salvataggio riguardino sempre e solo quell'account, che un valore sconosciuto venga rifiutato prima di
 * qualsiasi salvataggio e che l'errore indichi ogni campo da correggere. Tabella di decisione su tema (valido,
 * sconosciuto) e aspetto (valido, sconosciuto); valori sconosciuti scelti fra nullo, vuoto, maiuscole diverse, spazi
 * e codici di altri elenchi.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Controller di tema e aspetto dell'account")
class TemaAccountControllerTest {

    private static final UUID MIO = UUID.fromString("9d3f2a10-7c4b-4e21-8a6f-1b2c3d4e5f60");

    @Mock
    private PreferenzeAccount preferenze;

    private TemaAccountController controller;
    private IdentitaAutenticata sessione;

    @BeforeEach
    void crea() {
        controller = new TemaAccountController(preferenze);
        sessione = new IdentitaAutenticata(MIO, RuoloUtente.OPT);
    }

    @Test
    @DisplayName("La lettura restituisce la coppia dell'account della sessione con i due elenchi")
    void leggeLaSessione() {
        when(preferenze.intestazione(MIO)).thenReturn(Optional.of(new Intestazione(MIO, "OPT Aurora", RuoloUtente.OPT,
            TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO, null)));

        TemaAccount letto = controller.leggi(sessione);

        assertThat(letto.tema()).isEqualTo("BANCO_ALIMENTARE");
        assertThat(letto.aspetto()).isEqualTo("SCURO");
        assertThat(letto.temi()).isEqualTo(OpzioniInterfaccia.TEMI);
        assertThat(letto.aspetti()).isEqualTo(OpzioniInterfaccia.ASPETTI);
        verify(preferenze).intestazione(MIO);
        verifyNoMoreInteractions(preferenze);
    }

    @Test
    @DisplayName("Un account che non esiste più non ha tema da leggere: 404")
    void letturaDiUnAccountRimosso() {
        when(preferenze.intestazione(MIO)).thenReturn(Optional.empty());

        UtenzaNonTrovataException lanciata =
            catchThrowableOfType(UtenzaNonTrovataException.class, () -> controller.leggi(sessione));
        assertThat(lanciata).isNotNull();
        ResponseEntity<ErroreApi> risposta = new ErroriUtenze().nonTrovata(lanciata);

        assertThat(risposta.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(risposta.getBody().messaggio()).isEqualTo("Account non trovato.");
    }

    @Test
    @DisplayName("Un account rimosso fra l'accesso e il salvataggio: 404 con il messaggio del servizio")
    void salvataggioDiUnAccountRimosso() {
        doThrow(new UtenzaNonTrovataException("Account non trovato.")).when(preferenze)
            .scegliInterfaccia(MIO, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO);
        CorpoTema corpo = new CorpoTema("BANCO_ALIMENTARE", "SCURO");

        UtenzaNonTrovataException lanciata =
            catchThrowableOfType(UtenzaNonTrovataException.class, () -> controller.scegli(sessione, corpo));
        assertThat(lanciata).isNotNull();
        ResponseEntity<ErroreApi> risposta = new ErroriUtenze().nonTrovata(lanciata);

        assertThat(risposta.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(risposta.getBody().messaggio()).isEqualTo("Account non trovato.");
        verify(preferenze).scegliInterfaccia(MIO, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO);
        verifyNoMoreInteractions(preferenze);
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "PINGUINI_ALLA_FRAGOLA, CHIARO",
        "PINGUINI_ALLA_FRAGOLA, SCURO",
        "PINGUINI_ALLA_FRAGOLA, AUTOMATICO",
        "BANCO_ALIMENTARE,      CHIARO",
        "BANCO_ALIMENTARE,      SCURO",
        "BANCO_ALIMENTARE,      AUTOMATICO"
    })
    @DisplayName("Ogni coppia valida si salva per l'account della sessione e torna nella risposta")
    void salvaOgniCoppia(TemaInterfaccia tema, AspettoInterfaccia aspetto) {
        TemaAccount salvato = controller.scegli(sessione, new CorpoTema(tema.name(), aspetto.name()));

        verify(preferenze).scegliInterfaccia(MIO, tema, aspetto);
        verifyNoMoreInteractions(preferenze);
        assertThat(salvato.tema()).isEqualTo(tema.name());
        assertThat(salvato.aspetto()).isEqualTo(aspetto.name());
        assertThat(salvato.temi()).isEqualTo(OpzioniInterfaccia.TEMI);
        assertThat(salvato.aspetti()).isEqualTo(OpzioniInterfaccia.ASPETTI);
    }

    @ParameterizedTest(name = "tema «{0}»")
    @CsvSource(nullValues = "NULLO", value = {"NULLO", "''", "' '", "banco_alimentare", "Banco_Alimentare",
        "' BANCO_ALIMENTARE'", "CHIARO", "SCURO", "DISPOSITIVO", "VERDE", "BANCO_ALIMENTARE;"})
    @DisplayName("Un tema sconosciuto con un aspetto valido: 400 sul solo campo tema e nessun salvataggio")
    void temaSconosciuto(String tema) {
        CorpoTema corpo = new CorpoTema(tema, "SCURO");

        assertThatThrownBy(() -> controller.scegli(sessione, corpo))
            .isInstanceOfSatisfying(SceltaNonDisponibileException.class, errore -> {
                assertThat(errore.getMessage()).isEqualTo("Scegli uno dei temi disponibili.");
                assertThat(errore.campi()).containsExactly(Map.entry("tema", "Scegli uno dei temi disponibili."));
            });
        verifyNoInteractions(preferenze);
    }

    @ParameterizedTest(name = "aspetto «{0}»")
    @CsvSource(nullValues = "NULLO", value = {"NULLO", "''", "scuro", "Scuro", "'SCURO '", "DISPOSITIVO",
        "PINGUINI_ALLA_FRAGOLA", "NOTTE"})
    @DisplayName("Un aspetto sconosciuto con un tema valido: 400 sul solo campo aspetto e nessun salvataggio")
    void aspettoSconosciuto(String aspetto) {
        CorpoTema corpo = new CorpoTema("BANCO_ALIMENTARE", aspetto);

        assertThatThrownBy(() -> controller.scegli(sessione, corpo))
            .isInstanceOfSatisfying(SceltaNonDisponibileException.class, errore -> {
                assertThat(errore.getMessage()).isEqualTo("Scegli uno degli aspetti disponibili.");
                assertThat(errore.campi())
                    .containsExactly(Map.entry("aspetto", "Scegli uno degli aspetti disponibili."));
            });
        verifyNoInteractions(preferenze);
    }

    @Test
    @DisplayName("Entrambi sconosciuti: un messaggio solo e tutti e due i campi, nell'ordine tema e aspetto")
    void entrambiSconosciuti() {
        CorpoTema corpo = new CorpoTema("chiaro", null);

        assertThatThrownBy(() -> controller.scegli(sessione, corpo))
            .isInstanceOfSatisfying(SceltaNonDisponibileException.class, errore -> {
                assertThat(errore.getMessage()).isEqualTo("Scegli un tema e un aspetto fra quelli disponibili.");
                assertThat(errore.campi().keySet()).containsExactly("tema", "aspetto");
            });
        verifyNoInteractions(preferenze);
    }

    @Test
    @DisplayName("Il rifiuto diventa una risposta 400 con messaggio e campi da correggere")
    void rispostaDiErrore() {
        ResponseEntity<ErroreApi> risposta =
            controller.sceltaNonDisponibile(new SceltaNonDisponibileException(true, false));

        assertThat(risposta.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(risposta.getBody().messaggio()).isEqualTo("Scegli uno dei temi disponibili.");
        assertThat(risposta.getBody().campi()).containsOnlyKeys("tema");
    }

    @Test
    @DisplayName("Due account diversi salvano ognuno per sé: il controller non sceglie mai per un altro")
    void ognunoPerSe() {
        UUID altro = UUID.fromString("1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d");

        controller.scegli(new IdentitaAutenticata(altro, RuoloUtente.BANCO),
            new CorpoTema("BANCO_ALIMENTARE", "SCURO"));
        controller.scegli(sessione, new CorpoTema("PINGUINI_ALLA_FRAGOLA", "CHIARO"));

        verify(preferenze).scegliInterfaccia(altro, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO);
        verify(preferenze).scegliInterfaccia(MIO, TemaInterfaccia.PINGUINI_ALLA_FRAGOLA, AspettoInterfaccia.CHIARO);
        verifyNoMoreInteractions(preferenze);
    }
}
