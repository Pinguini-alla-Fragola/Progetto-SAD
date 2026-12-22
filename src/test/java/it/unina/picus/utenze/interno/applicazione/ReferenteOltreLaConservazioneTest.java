package it.unina.picus.utenze.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;
import it.unina.picus.utenze.interno.applicazione.ElencoAccountBanco.RicercaAccount;
import it.unina.picus.utenze.interno.dominio.FinestraRipristino;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa.RigaAccount;

/** Valori limite della conservazione di cinque anni sul referente dell'OPT, letto da scheda, elenco e rubrica. */
@Tag("unit")
@DisplayName("Referente di un'OPT revocata: il Banco lo vede fino alla scadenza della conservazione, esclusa")
class ReferenteOltreLaConservazioneTest {

    private static final Instant ORA = Instant.parse("2026-12-20T10:00:00Z");
    private static final Instant REVOCA_SCADUTA_ORA = Instant.parse("2021-12-20T10:00:00Z");
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    private final ElencoAccountJpa elenco = mock(ElencoAccountJpa.class);
    private final ServizioElencoAccountBanco servizio = new ServizioElencoAccountBanco(elenco,
            mock(AccountRepository.class), mock(RiferimentiCatalogo.class), new FinestraRipristino(Period.ofYears(5)),
            Clock.fixed(ORA, ZoneOffset.UTC));

    @Test
    @DisplayName("Alla scadenza il referente non si mostra più; i dati scelti dal Banco restano")
    void scaduta() {
        AccountAmministrativo account = letto(opt(StatoUtenza.REVOCATO, REVOCA_SCADUTA_ORA));

        assertThat(account.referente()).isNull();
        assertThat(account.revoca().profiloConservato()).isFalse();
        assertThat(account.nomeVisualizzato()).isEqualTo("Mensa di prova");
        assertThat(account.email()).isEqualTo("mensa@picus.test");
        assertThat(account.riferimento()).isEqualTo("OPT-01");
        assertThat(account.comuneCodice()).isEqualTo("napoli");
    }

    @Test
    @DisplayName("Un secondo prima della scadenza, o senza revoca, il referente resta")
    void conservata() {
        var referente = new ReferenteOpt("Maria", "Bianchi", "081 555 0123");

        assertThat(letto(opt(StatoUtenza.REVOCATO, REVOCA_SCADUTA_ORA.plusSeconds(1))).referente()).isEqualTo(referente);
        assertThat(letto(opt(StatoUtenza.ATTIVO, null)).referente()).isEqualTo(referente);
    }

    private AccountAmministrativo letto(RigaAccount riga) {
        when(elenco.cerca(any(), any())).thenReturn(List.of(riga));
        return servizio.cerca(BANCO, RicercaAccount.PRIMA_PAGINA).elementi().getFirst();
    }

    private static RigaAccount opt(StatoUtenza stato, Instant revocatoIl) {
        return new RigaAccount(UUID.randomUUID(), "Mensa di prova", "mensa@picus.test", "OPT-01", "napoli",
                RuoloUtente.OPT, stato, "Maria", "Bianchi", "081 555 0123", revocatoIl, null, null, null, null);
    }
}
