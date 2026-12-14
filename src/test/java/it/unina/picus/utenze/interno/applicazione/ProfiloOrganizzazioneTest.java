package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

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
            accounts, profili, null, null, null, Clock.systemUTC());

    private static AccountJpa optAttiva() {
        AccountJpa account =
                AccountJpa.inAttesaDiAttivazione("ente@picus.test", "Organizzazione demo", RuoloUtente.OPT);
        account.attivaConPassword("hash");
        return account;
    }

    private static AccountJpa optRevocata() {
        AccountJpa account = optAttiva();
        account.revoca(Instant.parse("2026-12-01T10:00:00Z"));
        return account;
    }

    @Test
    void restituisceLaSolaAnagraficaDellOptDellaSessione() {
        UUID id = UUID.randomUUID();
        when(accounts.findById(id)).thenReturn(Optional.of(optAttiva()));
        when(profili.findById(id)).thenReturn(Optional.of(
                new ProfiloOptJpa(id, "OPT-DEMO", "napoli")));

        assertThat(servizio.consultaPropriaOpt(new IdentitaAutenticata(id, RuoloUtente.OPT)))
                .contains(new ProfiloOrganizzazione("ente@picus.test", "OPT-DEMO", "napoli", null, null));
    }

    @ParameterizedTest(name = "ruolo {0}: nessun profilo")
    @EnumSource(value = RuoloUtente.class, names = {"BANCO", "OPERATORE"})
    void escludeGliAltriRuoliPrimaDiLeggereIlProfilo(RuoloUtente ruolo) {
        assertThat(servizio.consultaPropriaOpt(new IdentitaAutenticata(UUID.randomUUID(), ruolo))).isEmpty();
        verifyNoInteractions(accounts, profili);
    }

    @Test
    void escludeUnAccountOptCheNelFrattempoNonERisultaPiuAttivo() {
        UUID id = UUID.randomUUID();
        when(accounts.findById(id)).thenReturn(Optional.of(optRevocata()));

        assertThat(servizio.consultaPropriaOpt(new IdentitaAutenticata(id, RuoloUtente.OPT))).isEmpty();
        verifyNoInteractions(profili);
    }
}
