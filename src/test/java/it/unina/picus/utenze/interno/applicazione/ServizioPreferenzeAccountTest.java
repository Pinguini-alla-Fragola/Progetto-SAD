package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.applicazione.PreferenzeAccount.Intestazione;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.AccountRepository.IntestazioneAccount;

/**
 * Test di unità della #381 sul servizio che legge la testata dell'account e salva tema e aspetto (story #378,
 * criteri 1 e 4).
 *
 * Il repository è un mock: si verifica che la testata riporti i dati letti con una sola lettura per chiave primaria,
 * che il salvataggio usi un solo aggiornamento con la coppia completa e solo per l'account indicato dal chiamante, e
 * che un account non più esistente dia l'errore previsto invece di un salvataggio silenzioso. Classi di equivalenza:
 * account esistente o assente, per ogni ruolo; tema e aspetto presenti o nulli.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-381")
@Tag("unit")
@DisplayName("#381 Servizio delle preferenze dell'account")
class ServizioPreferenzeAccountTest {

    private static final UUID ACCOUNT = UUID.fromString("0b6a2d1c-6f0e-4d3a-9c51-2f7e8a1b4c90");

    @Mock
    private AccountRepository repository;

    private ServizioPreferenzeAccount servizio;

    @BeforeEach
    void crea() {
        servizio = new ServizioPreferenzeAccount(repository);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RuoloUtente.class)
    @DisplayName("La testata riporta nome, ruolo, tema, aspetto e foto letti, con l'id dell'account della sessione")
    void intestazioneLetta(RuoloUtente ruolo) {
        Long foto = ruolo == RuoloUtente.OPT ? 1_733_000_000L : null;
        when(repository.findIntestazioneById(ACCOUNT)).thenReturn(Optional.of(
            letta("Caritas Napoli", ruolo, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO, foto)));

        Optional<Intestazione> intestazione = servizio.intestazione(ACCOUNT);

        assertThat(intestazione).contains(new Intestazione(ACCOUNT, "Caritas Napoli", ruolo,
            TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.SCURO, foto));
        assertThat(intestazione.get().iniziali()).isEqualTo("CN");
        verify(repository).findIntestazioneById(ACCOUNT);
        verifyNoMoreInteractions(repository);
    }

    @Test
    @DisplayName("Un account non più esistente non ha testata")
    void intestazioneAssente() {
        when(repository.findIntestazioneById(ACCOUNT)).thenReturn(Optional.empty());

        assertThat(servizio.intestazione(ACCOUNT)).isEmpty();
    }

    @Test
    @DisplayName("Tema e aspetto si salvano insieme, con un solo aggiornamento e solo per l'account indicato")
    void salvaLaCoppia() {
        when(repository.aggiornaInterfaccia(ACCOUNT, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.AUTOMATICO))
            .thenReturn(1);

        servizio.scegliInterfaccia(ACCOUNT, TemaInterfaccia.BANCO_ALIMENTARE, AspettoInterfaccia.AUTOMATICO);

        verify(repository).aggiornaInterfaccia(ACCOUNT, TemaInterfaccia.BANCO_ALIMENTARE,
            AspettoInterfaccia.AUTOMATICO);
        verifyNoMoreInteractions(repository);
    }

    @Test
    @DisplayName("Tornare ai predefiniti è una scelta come le altre e si salva")
    void tornaAiPredefiniti() {
        when(repository.aggiornaInterfaccia(ACCOUNT, TemaInterfaccia.PREDEFINITO, AspettoInterfaccia.PREDEFINITO))
            .thenReturn(1);

        servizio.scegliInterfaccia(ACCOUNT, TemaInterfaccia.PREDEFINITO, AspettoInterfaccia.PREDEFINITO);

        verify(repository).aggiornaInterfaccia(ACCOUNT, TemaInterfaccia.PINGUINI_ALLA_FRAGOLA,
            AspettoInterfaccia.CHIARO);
    }

    @Test
    @DisplayName("Se nessuna riga cambia l'account non esiste più: errore, non un salvataggio silenzioso")
    void accountAssente() {
        when(repository.aggiornaInterfaccia(any(), any(), any())).thenReturn(0);

        assertThatThrownBy(() -> servizio.scegliInterfaccia(ACCOUNT, TemaInterfaccia.BANCO_ALIMENTARE,
            AspettoInterfaccia.SCURO))
            .isInstanceOf(UtenzaNonTrovataException.class)
            .hasMessage("Account non trovato.");
    }

    @Test
    @DisplayName("Senza tema o senza aspetto non parte nessun aggiornamento: mai metà della scelta")
    void sceltaIncompleta() {
        assertThatNullPointerException()
            .isThrownBy(() -> servizio.scegliInterfaccia(ACCOUNT, null, AspettoInterfaccia.SCURO))
            .withMessage("tema obbligatorio");
        assertThatNullPointerException()
            .isThrownBy(() -> servizio.scegliInterfaccia(ACCOUNT, TemaInterfaccia.BANCO_ALIMENTARE, null))
            .withMessage("aspetto obbligatorio");
        verifyNoInteractions(repository);
    }

    private static IntestazioneAccount letta(String nome, RuoloUtente ruolo, TemaInterfaccia tema,
                                             AspettoInterfaccia aspetto, Long fotoVersione) {
        return new IntestazioneAccount() {
            @Override
            public String getNome() {
                return nome;
            }

            @Override
            public RuoloUtente getRuolo() {
                return ruolo;
            }

            @Override
            public TemaInterfaccia getTema() {
                return tema;
            }

            @Override
            public AspettoInterfaccia getAspetto() {
                return aspetto;
            }

            @Override
            public Long getFotoVersione() {
                return fotoVersione;
            }
        };
    }
}
