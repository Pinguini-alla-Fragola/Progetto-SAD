package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;

/**
 * Un errore imprevisto su una riga, per esempio il database non raggiungibile, non toglie al Banco il report: le
 * righe già elaborate restano con il loro esito, la riga in errore e le successive dicono che cosa è successo.
 */
@Tag("unit")
@DisplayName("Importazione OPT interrotta da un errore imprevisto: il report arriva comunque")
class ImportazioneOptInterrottaTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final String INTESTAZIONE = "codice_struttura,nome_opt,comune,email\n";
    private static final String INVITO_ACCODATO = "Invito di attivazione accodato.";

    private final ElaborazioneRigaOpt elaborazione = mock(ElaborazioneRigaOpt.class);
    private final ImportazioneOptService importazione = new ImportazioneOptService(elaborazione, evento -> { });

    @Test
    @DisplayName("Le righe prima dell'errore restano registrate, quella in errore e le successive sono scartate")
    void reportCompletoDopoUnErroreImprevisto() {
        when(elaborazione.applica(eq(BANCO.accountId()), eq(2L), any(DatiOpt.class), isNull()))
                .thenReturn(new RisultatoRiga(2L, Esito.CREATA, List.of(INVITO_ACCODATO)));
        when(elaborazione.applica(eq(BANCO.accountId()), eq(3L), any(DatiOpt.class), isNull()))
                .thenThrow(new DataAccessResourceFailureException("connessione persa con OPT-B e ente-b@picus.test"));
        String csv = INTESTAZIONE
                + "OPT-A,Ente A,napoli,ente-a@picus.test\n"
                + "OPT-B,Ente B,napoli,ente-b@picus.test\n"
                + "OPT-C,Ente C,napoli,ente-c@picus.test\n";

        ReportImportazioneOpt report = importazione.importa(BANCO,
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), null);

        assertThat(report.righe())
                .extracting(RisultatoRiga::numeroRiga, RisultatoRiga::esito, RisultatoRiga::motivi)
                .containsExactly(
                        tuple(2L, Esito.CREATA, List.of(INVITO_ACCODATO)),
                        tuple(3L, Esito.SCARTATA, List.of(ImportazioneOptService.ERRORE_IMPREVISTO)),
                        tuple(4L, Esito.SCARTATA,
                                List.of("Riga non elaborata: l'importazione si è interrotta alla riga 3.")));
        assertThat(report.righe()).flatExtracting(RisultatoRiga::motivi)
                .as("i motivi non riportano i dati della riga in errore")
                .noneMatch(motivo -> motivo.contains("ente-b@picus.test"));
        verify(elaborazione, times(2)).applica(eq(BANCO.accountId()), anyLong(), any(DatiOpt.class), isNull());
    }
}
