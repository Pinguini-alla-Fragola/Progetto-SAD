package it.unina.picus.rendicontazione.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;
import it.unina.picus.rendicontazione.comune.Ruolo;
import it.unina.picus.rendicontazione.dominio.Anagrafica;
import it.unina.picus.rendicontazione.dominio.AnagraficheOperatori;
import it.unina.picus.rendicontazione.dominio.ArchivioSchede;
import it.unina.picus.rendicontazione.dominio.CatalogoFigure;
import it.unina.picus.rendicontazione.dominio.Completezza;
import it.unina.picus.rendicontazione.dominio.CompletezzeTrimestri;
import it.unina.picus.rendicontazione.dominio.DatiRicevuti;
import it.unina.picus.rendicontazione.dominio.FigureDiProva;
import it.unina.picus.rendicontazione.dominio.FinestreRettifica;
import it.unina.picus.rendicontazione.dominio.Scheda;
import it.unina.picus.rendicontazione.dominio.SchedaGiaInviataException;
import it.unina.picus.rendicontazione.dominio.TipologiaContratto;
import it.unina.picus.rendicontazione.dominio.Trimestre;

/** L'invio chiama Utenze fuori dalle transazioni e registra scheda, evento e trimestre in attesa in una sola. */
@Tag("unit")
@DisplayName("Invio della scheda: Utenze fuori dalle transazioni")
class InvioFuoriDallaTransazioneTest {

    private static final Trimestre TRIMESTRE = new Trimestre(2026, 2);
    private static final IdentitaAutenticata OPERATORE =
            new IdentitaAutenticata(UUID.randomUUID(), Ruolo.OPERATORE);
    private static final DatiRicevuti DATI = new DatiRicevuti(
            new DatiRicevuti.InquadramentoRicevuto("Napoli", LocalDate.of(1985, 8, 1), TipologiaContratto.CO_CO_CO,
                    null, new BigDecimal("18.40")),
            List.of(new DatiRicevuti.OreRicevute(FigureDiProva.ASSISTENTE_SOCIALE, BigDecimal.TEN)),
            new DatiRicevuti.AttivitaRicevuta(new DatiRicevuti.NucleiRicevuti(1, 0, 0),
                    new DatiRicevuti.DestinatariRicevuti(1, 0), new DatiRicevuti.EtaRicevuta(0, 1, 0, 0),
                    new DatiRicevuti.DiCuiRicevuti(0, 0, 0, 0)));

    private final Clock orologio = Clock.fixed(Instant.parse("2026-08-15T10:00:00Z"), ZoneOffset.UTC);
    private final ArchivioSchede archivio = mock(ArchivioSchede.class);
    private final CatalogoFigure catalogo = mock(CatalogoFigure.class);
    private final CompletezzeTrimestri completezze = mock(CompletezzeTrimestri.class);
    private final AnagraficheOperatori anagrafiche = mock(AnagraficheOperatori.class);
    /** Passi in ordine; una lettera T davanti dice che il passo è avvenuto in una transazione. */
    private final List<String> passi = new ArrayList<>();
    private CompilazioneSchede compilazione;

    @BeforeEach
    void prepara() {
        var transazioni = new TransazioniFinte();
        var calendario = new CalendarioMonitoraggio(orologio);
        var eventi = mock(EventiRendicontazione.class);
        when(archivio.delTrimestre(any(), any())).thenReturn(Optional.empty());
        when(catalogo.figure()).thenReturn(FigureDiProva.elencoIniziale());
        when(catalogo.bloccaPerScheda()).thenReturn(FigureDiProva.elencoIniziale());
        when(completezze.blocca(any())).thenReturn(Completezza.iniziale(TRIMESTRE));
        when(anagrafiche.anagrafica(any())).thenAnswer(chiamata -> {
            passo("anagrafica");
            return Optional.of(new Anagrafica("Marco", "Esposito", "SPSMRC85M01F839K"));
        });
        doAnswer(chiamata -> passo("evento")).when(eventi).schedaInviata(any());
        doAnswer(chiamata -> passo("completezza")).when(completezze).salva(any());
        doAnswer(chiamata -> passo("scheda")).when(archivio).registra(any());
        var finestre = mock(FinestreRettifica.class);
        var completezza = new VerificaCompletezza(completezze, archivio, finestre, () -> {
            passo("attivi");
            return Set.of(OPERATORE.accountId());
        }, eventi, calendario, orologio, transazioni);
        compilazione = new CompilazioneSchede(archivio, catalogo, finestre, anagrafiche, completezza, eventi,
                calendario, orologio, transazioni);
    }

    @Test
    @DisplayName("Anagrafica e operatori attivi si leggono senza transazione, prima e dopo la registrazione")
    void chiamateFuoriDallaTransazione() {
        compilazione.invia(OPERATORE, TRIMESTRE, DATI);

        assertThat(passi).containsExactly("anagrafica", "T scheda", "T evento", "T completezza", "attivi",
                "T completezza");
    }

    @Test
    @DisplayName("Un invio ripetuto riceve il conflitto senza chiedere l'anagrafica")
    void ripetuto() {
        when(archivio.delTrimestre(OPERATORE.accountId(), TRIMESTRE)).thenReturn(Optional.of(mock(Scheda.class)));

        assertThatThrownBy(() -> compilazione.invia(OPERATORE, TRIMESTRE, DATI))
                .isInstanceOf(SchedaGiaInviataException.class);

        verify(anagrafiche, never()).anagrafica(any());
        assertThat(passi).isEmpty();
    }

    @Test
    @DisplayName("Una scheda registrata mentre Utenze rispondeva ferma il secondo invio nella transazione")
    void registrataNelFrattempo() {
        when(archivio.delTrimestre(OPERATORE.accountId(), TRIMESTRE)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(mock(Scheda.class)));

        assertThatThrownBy(() -> compilazione.invia(OPERATORE, TRIMESTRE, DATI))
                .isInstanceOf(SchedaGiaInviataException.class);

        assertThat(passi).containsExactly("anagrafica");
    }

    private Object passo(String nome) {
        passi.add((TransactionSynchronizationManager.isActualTransactionActive() ? "T " : "") + nome);
        return null;
    }

    /** Transazioni senza database: basta che Spring le segni come attive sul thread. */
    private static final class TransazioniFinte extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transazione, TransactionDefinition definizione) {
            // Nessuna risorsa da aprire.
        }

        @Override
        protected void doCommit(DefaultTransactionStatus stato) {
            // Nessuna risorsa da confermare.
        }

        @Override
        protected void doRollback(DefaultTransactionStatus stato) {
            // Nessuna risorsa da annullare.
        }
    }
}
