package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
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
@DisplayName("Importazione OPT interrotta da un errore imprevisto: il report arriva comunque")
class ImportazioneOptInterrottaTest {

    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final String INTESTAZIONE = "codice_struttura,nome_opt,comune,email\n";

    private final ElaborazioneRigaOpt elaborazione = mock(ElaborazioneRigaOpt.class);
    private final ImportazioneOptService importazione = new ImportazioneOptService(elaborazione, evento -> { });

    @Test
    @DisplayName("Le righe prima dell'errore restano registrate, quella in errore e le successive sono scartate")
    void reportCompletoDopoUnErroreImprevisto() {
        when(elaborazione.applica(eq(BANCO.accountId()), anyLong(), any(DatiOpt.class))).thenAnswer(chiamata -> {
            long numero = chiamata.getArgument(1);
            if (numero == 3) {
                throw new DataAccessResourceFailureException("connessione persa con OPT-B e ente-b@picus.test");
            }
            return new RisultatoRiga(numero, Esito.CREATA, List.of("Invito di attivazione accodato."));
        });
        String csv = INTESTAZIONE
                + "OPT-A,Ente A,napoli,ente-a@picus.test\n"
                + "OPT-B,Ente B,napoli,ente-b@picus.test\n"
                + "OPT-C,Ente C,napoli,ente-c@picus.test\n";

        ReportImportazioneOpt report = importazione.importa(BANCO,
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));

        assertThat(report.righe()).extracting(RisultatoRiga::numeroRiga).containsExactly(2L, 3L, 4L);
        assertThat(report.righe()).extracting(RisultatoRiga::esito)
                .containsExactly(Esito.CREATA, Esito.SCARTATA, Esito.SCARTATA);
        assertThat(report.righe().get(1).motivi()).containsExactly(ImportazioneOptService.ERRORE_IMPREVISTO);
        assertThat(report.righe().get(2).motivi())
                .containsExactly("Riga non elaborata: l'importazione si è interrotta alla riga 3.");
        assertThat(report.righe()).flatExtracting(RisultatoRiga::motivi)
                .noneMatch(motivo -> motivo.contains("ente-b@picus.test"));
        verify(elaborazione, times(2)).applica(eq(BANCO.accountId()), anyLong(), any(DatiOpt.class));
    }
}
