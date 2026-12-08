package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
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
import org.springframework.context.ApplicationEventPublisher;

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

    @Mock
    private ApplicationEventPublisher eventi;

    private SollecitoLettura servizio;
    private final UUID comunicazione = UUID.randomUUID();
    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    @BeforeEach
    void crea() {
        servizio = new ServizioSollecitoLettura(archivio, eventi, Clock.fixed(ORA, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Il Banco sollecita con l'istante del server, sa quanti hanno avuto il promemoria e le email partono")
    void sollecita() {
        when(archivio.sollecitaChiNonHaLetto(comunicazione, ORA)).thenReturn(OptionalInt.of(3));

        assertThat(servizio.sollecita(banco, comunicazione)).isEqualTo(3);
        verify(eventi).publishEvent(new AvvisiEmailAccodati(comunicazione));
    }

    @Test
    @DisplayName("Se hanno già confermato tutti non ci sono email da far partire")
    void nessunoDaSollecitare() {
        when(archivio.sollecitaChiNonHaLetto(comunicazione, ORA)).thenReturn(OptionalInt.of(0));

        assertThat(servizio.sollecita(banco, comunicazione)).isZero();
        verifyNoInteractions(eventi);
    }

    @Test
    @DisplayName("Comunicazione inesistente: RisorsaComunicazioniNonTrovataException")
    void inesistente() {
        when(archivio.sollecitaChiNonHaLetto(comunicazione, ORA)).thenReturn(OptionalInt.empty());

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione))
                .isInstanceOf(RisorsaComunicazioniNonTrovataException.class);
        verifyNoInteractions(eventi);
    }

    @ParameterizedTest(name = "Un account {0} non sollecita e l'archivio non viene toccato")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    void soloIlBanco(RuoloUtente ruolo) {
        var attore = new IdentitaAutenticata(UUID.randomUUID(), ruolo);

        assertThatThrownBy(() -> servizio.sollecita(attore, comunicazione)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(archivio, eventi);
    }
}
