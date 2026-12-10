package it.unina.picus.utenze.interno.applicazione;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.ProfiloOrganizzazione;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

@Tag("unit")
class ProfiloOrganizzazioneTest {
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final ProfiloOptRepository profili = mock(ProfiloOptRepository.class);
    private final ServizioAmministrazioneUtenze servizio = new ServizioAmministrazioneUtenze(
            accounts, profili, null, null, null, null, Clock.systemUTC());

    private static AccountJpa opt(boolean attiva) {
        AccountJpa account = AccountJpa.inAttesaDiAttivazione("ente@picus.test", "Organizzazione demo", RuoloUtente.OPT);
        account.attivaConPassword("hash");
        if (!attiva) {
            account.revoca(Instant.parse("2026-12-01T10:00:00Z"));
        }
        return account;
    }

    @Test
    void restituisceLaSolaAnagraficaDellOptDellaSessione() {
        UUID id = UUID.randomUUID();
        when(accounts.findById(id)).thenReturn(Optional.of(opt(true)));
        when(profili.findById(id)).thenReturn(Optional.of(
                new ProfiloOptJpa(id, "OPT-DEMO", "napoli")));

        assertEquals(new ProfiloOrganizzazione("ente@picus.test", "OPT-DEMO", "napoli", null, null),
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
        when(accounts.findById(id)).thenReturn(Optional.of(opt(false)));

        assertTrue(servizio.consultaPropriaOpt(new IdentitaAutenticata(id, RuoloUtente.OPT)).isEmpty());
        verifyNoInteractions(profili);
    }
}
