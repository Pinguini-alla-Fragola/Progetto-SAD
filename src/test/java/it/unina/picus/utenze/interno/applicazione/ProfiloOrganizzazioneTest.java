package it.unina.picus.utenze.interno.applicazione;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.ProfiloOrganizzazione;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

@Tag("unit")
class ProfiloOrganizzazioneTest {
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final ProfiloOptRepository profili = mock(ProfiloOptRepository.class);
    private final UtenzeService servizio = new UtenzeService(
            accounts, profili, null, null, null, mock(PasswordEncoder.class), null, null);

    @Test
    void restituisceLaSolaAnagraficaDellOptDellaSessione() {
        UUID id = UUID.randomUUID();
        when(accounts.findById(id)).thenReturn(Optional.of(
                new AccountJpa("ente@picus.test", "hash", "Organizzazione demo", "OPT", "ATTIVO")));
        when(profili.findById(id)).thenReturn(Optional.of(
                new ProfiloOptJpa(id, "OPT-DEMO", "napoli", "00000000000")));

        assertEquals(new ProfiloOrganizzazione("ente@picus.test", "OPT-DEMO", "napoli", "00000000000"),
                servizio.consultaPropriaOpt(new IdentitaAutenticata(id, RuoloUtente.OPT)).orElseThrow());
    }

    @Test
    void escludeGliAltriRuoliPrimaDiLeggereIlProfilo() {
        assertTrue(servizio.consultaPropriaOpt(new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO)).isEmpty());
        assertTrue(servizio.consultaPropriaOpt(new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPERATORE)).isEmpty());
        verifyNoInteractions(accounts, profili);
    }

    @Test
    void escludeUnAccountOptCheNelFrattempoNonERisultaPiuAttivo() {
        UUID id = UUID.randomUUID();
        when(accounts.findById(id)).thenReturn(Optional.of(
                new AccountJpa("ente@picus.test", "hash", "Organizzazione demo", "OPT", "REVOCATO")));

        assertTrue(servizio.consultaPropriaOpt(new IdentitaAutenticata(id, RuoloUtente.OPT)).isEmpty());
        verifyNoInteractions(profili);
    }
}
