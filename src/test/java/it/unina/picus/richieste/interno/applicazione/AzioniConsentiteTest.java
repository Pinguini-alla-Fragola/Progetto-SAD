package it.unina.picus.richieste.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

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

    @ParameterizedTest(name = "{0} su una pratica {2}")
    @MethodSource("azioniPerAttoreEStato")
    @DisplayName("Il Banco vede i comandi dello stato, titolare ed erogatore solo l'annullamento")
    void azioniPerAttoreEStato(String attore, IdentitaAutenticata identita, StatoRichiesta stato,
            Set<AzioneRichiesta> attese) {
        assertThat(AzioniConsentite.per(identita, pratica(stato))).containsExactlyInAnyOrderElementsOf(attese);
    }

    static Stream<Arguments> azioniPerAttoreEStato() {
        return Stream.of(
                Arguments.of("Banco", BANCO, StatoRichiesta.CREATA,
                        Set.of(AzioneRichiesta.PRENDI_IN_CARICO, AzioneRichiesta.ANNULLA)),
                Arguments.of("Banco", BANCO, StatoRichiesta.IN_PROGRAMMAZIONE,
                        Set.of(AzioneRichiesta.CONFERMA, AzioneRichiesta.RIFIUTA, AzioneRichiesta.ANNULLA)),
                Arguments.of("OPT titolare", OPT_TITOLARE, StatoRichiesta.PRESA_IN_CARICO,
                        Set.of(AzioneRichiesta.ANNULLA)),
                Arguments.of("operatore assegnato", OPERATORE_ASSEGNATO, StatoRichiesta.CONFERMATA,
                        Set.of(AzioneRichiesta.ANNULLA)));
    }

    @Test
    @DisplayName("Una pratica annullata non propone comandi")
    void unaPraticaAnnullataNonProponeComandi() {
        assertThat(AzioniConsentite.per(BANCO, pratica(StatoRichiesta.ANNULLATA))).isEmpty();
    }

    private static RichiestaDiMisura pratica(StatoRichiesta stato) {
        boolean assegnata = stato == StatoRichiesta.IN_PROGRAMMAZIONE || stato == StatoRichiesta.CONFERMATA;
        return new RichiestaDiMisura(UUID.randomUUID(), TITOLARE, 1L, TipoDestinatario.PERSONA, "napoli",
                "Descrizione sintetica", Instant.parse("2026-11-01T09:00:00Z"), stato,
                assegnata ? EROGATORE : null, null, null, assegnata ? AmbitoContatto.STESSO_COMUNE : null);
    }
}
