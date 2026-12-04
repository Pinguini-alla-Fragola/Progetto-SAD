package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** La vista propone solo i comandi ammessi dallo stato e consentiti all'attore. */
@Tag("unit")
@DisplayName("Azioni consentite per la vista")
class AzioniConsentiteTest {

    private static final UUID TITOLARE = UUID.randomUUID();
    private static final UUID EROGATORE = UUID.randomUUID();
    private static final IdentitaAutenticata BANCO = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private static final IdentitaAutenticata OPT_TITOLARE = new IdentitaAutenticata(TITOLARE, RuoloUtente.OPT);
    private static final IdentitaAutenticata OPERATORE_ASSEGNATO =
            new IdentitaAutenticata(EROGATORE, RuoloUtente.OPERATORE);

    @Test
    void ilBancoVedeIComandiDelloStato() {
        assertThat(AzioniConsentite.per(BANCO, pratica(StatoRichiesta.CREATA)))
                .containsExactlyInAnyOrder(AzioneRichiesta.PRENDI_IN_CARICO, AzioneRichiesta.ANNULLA);
        assertThat(AzioniConsentite.per(BANCO, pratica(StatoRichiesta.IN_PROGRAMMAZIONE)))
                .containsExactlyInAnyOrder(AzioneRichiesta.CONFERMA, AzioneRichiesta.RIFIUTA, AzioneRichiesta.ANNULLA);
    }

    @Test
    void titolareEdErogatoreVedonoSoloLAnnullamento() {
        assertThat(AzioniConsentite.per(OPT_TITOLARE, pratica(StatoRichiesta.PRESA_IN_CARICO)))
                .containsExactly(AzioneRichiesta.ANNULLA);
        assertThat(AzioniConsentite.per(OPERATORE_ASSEGNATO, pratica(StatoRichiesta.CONFERMATA)))
                .containsExactly(AzioneRichiesta.ANNULLA);
    }

    @Test
    void unaPraticaAnnullataNonProponeComandi() {
        assertThat(AzioniConsentite.per(BANCO, pratica(StatoRichiesta.ANNULLATA))).isEmpty();
    }

    private static RichiestaDiMisura pratica(StatoRichiesta stato) {
        boolean assegnata = stato == StatoRichiesta.IN_PROGRAMMAZIONE || stato == StatoRichiesta.CONFERMATA;
        return new RichiestaDiMisura(UUID.randomUUID(), TITOLARE, 1L, TipoDestinatario.PERSONA, "napoli",
                "Descrizione sintetica", Instant.parse("2026-11-01T09:00:00Z"), stato,
                assegnata ? EROGATORE : null, null, null, assegnata ? AmbitoErogazione.STESSO_COMUNE : null);
    }
}
