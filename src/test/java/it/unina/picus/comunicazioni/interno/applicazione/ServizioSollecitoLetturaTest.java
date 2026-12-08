package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.OptionalInt;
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

import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Promemoria del Banco a chi non ha letto, con l'archivio simulato. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Promemoria a chi non ha letto: servizio")
class ServizioSollecitoLetturaTest {

    private static final Instant ORA = Instant.parse("2026-12-08T09:00:00Z");

    @Mock
    private ArchivioComunicazioni archivio;

    private SollecitoLettura servizio;
    private final UUID comunicazione = UUID.randomUUID();
    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    @BeforeEach
    void crea() {
        servizio = new ServizioSollecitoLettura(archivio, Clock.fixed(ORA, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Il Banco sollecita con l'istante del server e riceve quanti hanno avuto il promemoria")
    void sollecita() {
        when(archivio.sollecitaChiNonHaLetto(comunicazione, ORA)).thenReturn(OptionalInt.of(3));

        assertThat(servizio.sollecita(banco, comunicazione)).isEqualTo(3);
    }

    @Test
    @DisplayName("Comunicazione inesistente: RisorsaComunicazioniNonTrovataException")
    void inesistente() {
        when(archivio.sollecitaChiNonHaLetto(comunicazione, ORA)).thenReturn(OptionalInt.empty());

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione))
                .isInstanceOf(RisorsaComunicazioniNonTrovataException.class);
    }

    @ParameterizedTest(name = "Un account {0} non sollecita e l'archivio non viene toccato")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    void soloIlBanco(RuoloUtente ruolo) {
        var attore = new IdentitaAutenticata(UUID.randomUUID(), ruolo);

        assertThatThrownBy(() -> servizio.sollecita(attore, comunicazione)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(archivio);
    }
}
