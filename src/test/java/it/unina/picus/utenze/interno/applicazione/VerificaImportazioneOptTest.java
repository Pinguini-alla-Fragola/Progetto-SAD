package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;

/**
 * Controllo del CSV prima dell'importazione: ogni riga valida passa dalla previsione e mai dall'elaborazione che
 * scrive; le righe con errori di lettura o di formato sono scartate con il loro motivo, come all'importazione.
 */
@Tag("unit")
@DisplayName("Controllo del CSV delle OPT senza registrare nulla")
class VerificaImportazioneOptTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final String INTESTAZIONE = "codice_struttura,nome_opt,comune,email\n";

    private final ElaborazioneRigaOpt elaborazione = mock(ElaborazioneRigaOpt.class);
    private final ImportazioneOptService importazione = new ImportazioneOptService(elaborazione, evento -> { });

    @Test
    @DisplayName("Le righe valide hanno l'esito previsto, quelle non valide il motivo; nessuna riga viene registrata")
    void prevedeSenzaRegistrare() {
        when(elaborazione.prevedi(anyLong(), any(DatiOpt.class))).thenAnswer(chiamata -> {
            long numero = chiamata.getArgument(0);
            DatiOpt dati = chiamata.getArgument(1);
            Esito esito = "OPT-A".equals(dati.codiceStruttura()) ? Esito.CREATA : Esito.AGGIORNATA;
            return new ElaborazioneRigaOpt.Previsione(new RisultatoRiga(numero, esito, List.of()), null);
        });
        String csv = INTESTAZIONE
                + "OPT-A,Ente A,napoli,ente-a@picus.test\n"
                + "OPT-B,Ente B,napoli,ente-b@picus.test\n"
                + "OPT-C,Ente C,napoli,non-un-indirizzo\n";

        AnteprimaImportazioneOpt report = importazione.verificaConAvvisi(BANCO, csv(csv)).anteprima();

        assertThat(report.righe())
                .extracting(RisultatoRiga::numeroRiga, RisultatoRiga::esito, RisultatoRiga::motivi)
                .containsExactly(
                        tuple(2L, Esito.CREATA, List.of()),
                        tuple(3L, Esito.AGGIORNATA, List.of()),
                        tuple(4L, Esito.SCARTATA, List.of("Inserisci un indirizzo email valido.")));
        verify(elaborazione, never()).applica(any(UUID.class), anyLong(), any(DatiOpt.class), any());
    }

    @Test
    @DisplayName("Una colonna del vecchio modello, come il codice fiscale, non serve più: la riga si legge lo stesso")
    void colonnaInPiuIgnorata() {
        when(elaborazione.prevedi(anyLong(), any(DatiOpt.class)))
                .thenAnswer(chiamata -> new ElaborazioneRigaOpt.Previsione(
                        new RisultatoRiga(chiamata.getArgument(0), Esito.CREATA, List.of()), null));
        String csv = "codice_struttura,nome_opt,comune,codice_fiscale,email\n"
                + "OPT-A,Ente A,napoli,12345678903,ente-a@picus.test\n";

        assertThat(importazione.verificaConAvvisi(BANCO, csv(csv)).anteprima().righe()).extracting(RisultatoRiga::esito)
                .containsExactly(Esito.CREATA);
    }

    @Test
    @DisplayName("Solo il Banco controlla un file")
    void soloIlBanco() {
        IdentitaAutenticata opt = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);

        assertThatThrownBy(() -> importazione.verificaConAvvisi(opt, csv(INTESTAZIONE)))
                .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(elaborazione);
    }

    private static ByteArrayInputStream csv(String testo) {
        return new ByteArrayInputStream(testo.getBytes(StandardCharsets.UTF_8));
    }
}
