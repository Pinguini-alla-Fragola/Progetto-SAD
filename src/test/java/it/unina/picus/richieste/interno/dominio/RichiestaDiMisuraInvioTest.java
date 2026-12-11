package it.unina.picus.richieste.interno.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/**
 * Creazione della pratica all'invio (#48, criterio 1 della #99) e riconoscimento dei ritenti.
 */
@DisplayName("Creazione della richiesta all'invio")
@Tag("unit")
class RichiestaDiMisuraInvioTest {

    private static final Instant ISTANTE = Instant.parse("2026-11-17T10:00:00Z");
    private static final DatiInvio DATI_INVIO = new DatiInvio(1L, TipoDestinatario.PERSONA, "napoli", "Testo");

    @Test
    @DisplayName("Una richiesta inviata è Creata, senza erogatore né accordo, con titolare e istante ricevuti")
    void inviataInCreata() {
        UUID titolare = UUID.randomUUID();
        UUID riferimento = UUID.randomUUID();
        var dati = new DatiInvio(4L, TipoDestinatario.NUCLEO, "napoli", "Bisogno generico");

        var richiesta = RichiestaDiMisura.inviata(titolare, dati, ISTANTE, riferimento);

        assertThat(richiesta.id()).isNotNull();
        assertThat(richiesta)
                .extracting(RichiestaDiMisura::titolareId, RichiestaDiMisura::misuraId,
                        RichiestaDiMisura::tipoDestinatario, RichiestaDiMisura::comuneCodice,
                        RichiestaDiMisura::description, RichiestaDiMisura::inviataIl, RichiestaDiMisura::stato,
                        RichiestaDiMisura::riferimentoInvio)
                .containsExactly(titolare, 4L, TipoDestinatario.NUCLEO, "napoli", "Bisogno generico", ISTANTE,
                        StatoRichiesta.CREATA, riferimento);
        assertThat(richiesta)
                .extracting(RichiestaDiMisura::erogatoreId, RichiestaDiMisura::erogatoreAmbito,
                        RichiestaDiMisura::accordo)
                .as("senza erogatore né accordo")
                .containsOnlyNulls();
    }

    @Test
    @DisplayName("Ogni invio riceve un identificativo distinto, anche con dati uguali")
    void identificativiDistinti() {
        var dati = new DatiInvio(1L, TipoDestinatario.PERSONA, "napoli", null);
        UUID titolare = UUID.randomUUID();

        assertThat(RichiestaDiMisura.inviata(titolare, dati, ISTANTE, null).id())
                .isNotEqualTo(RichiestaDiMisura.inviata(titolare, dati, ISTANTE, null).id());
    }

    @Test
    @DisplayName("Lo stesso invio, con dati uguali, è riconosciuto")
    void stessoInvio() {
        var richiesta = RichiestaDiMisura.inviata(UUID.randomUUID(), DATI_INVIO, ISTANTE, UUID.randomUUID());

        assertThat(richiesta.stessoInvio(DATI_INVIO)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invioDiverso")
    @DisplayName("Non è lo stesso invio se cambia misura, destinatario, comune o descrizione")
    void invioDiverso(String cosaCambia, DatiInvio altri) {
        var richiesta = RichiestaDiMisura.inviata(UUID.randomUUID(), DATI_INVIO, ISTANTE, UUID.randomUUID());

        assertThat(richiesta.stessoInvio(altri)).isFalse();
    }

    static Stream<Arguments> invioDiverso() {
        return Stream.of(
                Arguments.of("misura", new DatiInvio(2L, TipoDestinatario.PERSONA, "napoli", "Testo")),
                Arguments.of("destinatario", new DatiInvio(1L, TipoDestinatario.NUCLEO, "napoli", "Testo")),
                Arguments.of("comune", new DatiInvio(1L, TipoDestinatario.PERSONA, "portici", "Testo")),
                Arguments.of("descrizione", new DatiInvio(1L, TipoDestinatario.PERSONA, "napoli", null)));
    }
}
