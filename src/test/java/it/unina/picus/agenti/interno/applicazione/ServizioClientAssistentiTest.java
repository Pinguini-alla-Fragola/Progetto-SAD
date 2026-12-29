package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.agenti.interno.dominio.DocumentoClient;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonLeggibileException;
import it.unina.picus.agenti.interno.dominio.DocumentoClientNonValidoException;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;

@DisplayName("Assistenti AI: documento del client quando il suo sito non risponde")
@Tag("unit")
@Tag("task-603")
class ServizioClientAssistentiTest {

    private static final URI CLIENT = URI.create("https://assistente.example/client.json");
    private static final DocumentoClient DOCUMENTO = new DocumentoClient(CLIENT, "Assistente di prova",
            List.of("https://assistente.example/callback"));
    private static final Instant INIZIO = Instant.parse("2026-12-13T09:00:00Z");

    private final DocumentiClient documenti = mock(DocumentiClient.class);
    private final DocumentiCustoditi custoditi = mock(DocumentiCustoditi.class);
    private final ServizioImpostazioniAssistenti impostazioni = mock(ServizioImpostazioniAssistenti.class);
    private final Clock orologio = mock(Clock.class);
    private final ServizioClientAssistenti client = new ServizioClientAssistenti(documenti, custoditi, impostazioni,
            orologio);

    @BeforeEach
    void prepara() {
        when(custoditi.documento(any())).thenReturn(Optional.empty());
        when(impostazioni.dominiAmmessi()).thenReturn(new DominiAmmessi(Set.of("assistente.example")));
        dopo(Duration.ZERO);
    }

    @Test
    @DisplayName("Con la copia scaduta e il sito fermo vale l'ultima copia, senza ripetere subito la lettura")
    void sitoFermo() {
        leggeE(DOCUMENTO);
        assertThat(client.client(CLIENT.toString())).contains(DOCUMENTO);

        dopo(Duration.ofMinutes(11));
        fallisceCon(new DocumentoClientNonLeggibileException("documento troppo lento"));

        assertThat(client.client(CLIENT.toString())).contains(DOCUMENTO);
        assertThat(client.client(CLIENT.toString())).contains(DOCUMENTO);
        verify(documenti, times(2)).leggi(eq(CLIENT), any());
    }

    @Test
    @DisplayName("Oltre un giorno dalla scadenza la copia non vale più")
    void copiaTroppoVecchia() {
        leggeE(DOCUMENTO);
        client.client(CLIENT.toString());

        dopo(Duration.ofHours(25));
        fallisceCon(new DocumentoClientNonLeggibileException("documento troppo lento"));

        assertThat(client.client(CLIENT.toString())).isEmpty();
    }

    @Test
    @DisplayName("Un documento che viola le regole non ha tolleranza, nemmeno se poi il sito si ferma")
    void documentoNonValido() {
        leggeE(DOCUMENTO);
        client.client(CLIENT.toString());

        dopo(Duration.ofMinutes(11));
        fallisceCon(new DocumentoClientNonValidoException("risposta 404"));
        assertThat(client.client(CLIENT.toString())).isEmpty();

        dopo(Duration.ofMinutes(14));
        fallisceCon(new DocumentoClientNonLeggibileException("documento troppo lento"));
        assertThat(client.client(CLIENT.toString())).isEmpty();
    }

    @Test
    @DisplayName("Al primo collegamento non c'è una copia; un dominio tolto dal Banco non vale mai")
    void senzaCopiaODominioTolto() {
        fallisceCon(new DocumentoClientNonLeggibileException("documento troppo lento"));
        assertThat(client.client(CLIENT.toString())).isEmpty();

        dopo(Duration.ofMinutes(3));
        leggeE(DOCUMENTO);
        assertThat(client.client(CLIENT.toString())).contains(DOCUMENTO);
        when(impostazioni.dominiAmmessi()).thenReturn(new DominiAmmessi(Set.of()));
        assertThat(client.client(CLIENT.toString())).isEmpty();
    }

    private void leggeE(DocumentoClient documento) {
        org.mockito.Mockito.doReturn(documento).when(documenti).leggi(eq(CLIENT), any());
    }

    private void fallisceCon(RuntimeException errore) {
        org.mockito.Mockito.doThrow(errore).when(documenti).leggi(eq(CLIENT), any());
    }

    private void dopo(Duration trascorso) {
        when(orologio.instant()).thenReturn(INIZIO.plus(trascorso));
    }
}
