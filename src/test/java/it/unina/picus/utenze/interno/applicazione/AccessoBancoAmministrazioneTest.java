package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;

/**
 * I servizi amministrativi degli account controllano da sé che l'attore sia il Banco, senza contare sul solo
 * controllo delle rotte HTTP: un'altra identità è respinta prima di leggere o scrivere qualcosa.
 */
@DisplayName("Servizi amministrativi degli account riservati al Banco")
class AccessoBancoAmministrazioneTest {

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final ProfiloOptRepository profiliOpt = mock(ProfiloOptRepository.class);
    private final ProfiloOperatoreRepository profiliOperatore = mock(ProfiloOperatoreRepository.class);
    private final TokenAttivazioneRepository tokensAttivazione = mock(TokenAttivazioneRepository.class);
    private final TokenRecuperoPasswordRepository tokensRecupero = mock(TokenRecuperoPasswordRepository.class);
    private final AttivazioneUtenzaService attivazione = mock(AttivazioneUtenzaService.class);
    private final ConsegnaLinkAttivazione consegna = mock(ConsegnaLinkAttivazione.class);
    private final ConclusioneReinvio conclusione = mock(ConclusioneReinvio.class);
    private final ElaborazioneRigaOpt elaborazione = mock(ElaborazioneRigaOpt.class);
    private final RiferimentiCatalogo catalogo = mock(RiferimentiCatalogo.class);

    private final ServizioAmministrazioneUtenze amministrazione = new ServizioAmministrazioneUtenze(
            accounts, profiliOpt, profiliOperatore, new AccountBloccati(accounts, tokensAttivazione, tokensRecupero),
            mock(PasskeyRepository.class), null, Clock.systemUTC());
    private final RegistrazioneOptService registrazione =
            new RegistrazioneOptService(accounts, profiliOpt, attivazione, catalogo);
    private final ReinvioInvitoBanco reinvio = new ReinvioInvitoBanco(attivazione, consegna, conclusione);
    private final ImportazioneOptService importazione = new ImportazioneOptService(elaborazione);

    static Stream<IdentitaAutenticata> attoriNonBanco() {
        return Stream.of(
                new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT),
                new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPERATORE),
                new IdentitaAutenticata(null, RuoloUtente.BANCO),
                null);
    }

    @ParameterizedTest
    @MethodSource("attoriNonBanco")
    @DisplayName("Revoca di OPT e operatori respinta per chi non è il Banco")
    void revocaRiservataAlBanco(IdentitaAutenticata attore) {
        UUID account = UUID.randomUUID();

        assertThatThrownBy(() -> amministrazione.revocaUtenzaOpt(attore, account))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> amministrazione.revocaUtenzaOperatore(attore, account))
                .isInstanceOf(AccessoNegatoException.class);

        verifyNoInteractions(accounts, tokensAttivazione, tokensRecupero);
    }

    @ParameterizedTest
    @MethodSource("attoriNonBanco")
    @DisplayName("Registrazione, reinvio dell'invito e importazione delle OPT respinti per chi non è il Banco")
    void registrazioneEImportazioneRiservateAlBanco(IdentitaAutenticata attore) {
        var comando = new ComandoRegistrazioneOpt("OPT-1", "OPT di prova", "napoli", "opt@picus.test");
        var file = new ByteArrayInputStream(
                "codice_struttura,nome_opt,comune,email\n".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> registrazione.registraOpt(attore, comando))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> reinvio.reinvia(attore, UUID.randomUUID(), RuoloUtente.OPT))
                .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> importazione.importa(attore, file))
                .isInstanceOf(AccessoNegatoException.class);

        verifyNoInteractions(accounts, profiliOpt, attivazione, consegna, conclusione, elaborazione, catalogo);
    }
}
