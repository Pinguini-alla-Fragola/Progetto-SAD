package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.RegolaDestinatari;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Promemoria del Banco a chi non ha letto, a tutti o agli account scelti con i filtri, con l'archivio simulato. */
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

    @Test
    @DisplayName("Con gli account scelti il promemoria va solo a loro: identificativi letti una volta sola")
    void soloAgliScelti() {
        UUID primo = UUID.randomUUID();
        UUID secondo = UUID.randomUUID();
        when(archivio.sollecitaChiNonHaLetto(comunicazione, Set.of(primo, secondo), ORA))
                .thenReturn(OptionalInt.of(2));

        int sollecitati = servizio.sollecita(banco, comunicazione,
                List.of(primo.toString(), " " + secondo + " ", primo.toString()));

        assertThat(sollecitati).isEqualTo(2);
        verify(archivio, never()).sollecitaChiNonHaLetto(comunicazione, ORA);
        verify(eventi).publishEvent(new AvvisiEmailAccodati(comunicazione));
    }

    @Test
    @DisplayName("Se tra gli scelti hanno già confermato tutti, zero e nessuna email")
    void sceltiGiaConfermati() {
        UUID scelto = UUID.randomUUID();
        when(archivio.sollecitaChiNonHaLetto(comunicazione, Set.of(scelto), ORA)).thenReturn(OptionalInt.of(0));

        assertThat(servizio.sollecita(banco, comunicazione, List.of(scelto.toString()))).isZero();
        verifyNoInteractions(eventi);
    }

    @Test
    @DisplayName("Con gli account scelti, una comunicazione inesistente resta RisorsaComunicazioniNonTrovataException")
    void sceltiComunicazioneInesistente() {
        UUID scelto = UUID.randomUUID();
        when(archivio.sollecitaChiNonHaLetto(comunicazione, Set.of(scelto), ORA)).thenReturn(OptionalInt.empty());

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, List.of(scelto.toString())))
                .isInstanceOf(RisorsaComunicazioniNonTrovataException.class);
    }

    @Test
    @DisplayName("Oltre il massimo di account il promemoria non parte e l'archivio non viene toccato")
    void troppiAccount() {
        List<String> troppi = IntStream.rangeClosed(0, RegolaDestinatari.MASSIMO_GRUPPO)
                .mapToObj(i -> UUID.randomUUID().toString()).toList();

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, troppi))
                .isInstanceOfSatisfying(DatiComunicazioneNonValidiException.class, e -> assertThat(e.campi())
                        .containsEntry(SollecitoLettura.CAMPO_DESTINATARI, ServizioSollecitoLettura.MESSAGGIO_TROPPI));
        verifyNoInteractions(archivio, eventi);
    }

    @ParameterizedTest(name = "Account non riconosciuto «{0}»: errore sul campo, senza ripetere il valore")
    @ValueSource(strings = {"", "non-un-id", "123"})
    void accountIlleggibile(String valore) {
        List<String> scelti = new ArrayList<>(Arrays.asList(UUID.randomUUID().toString(), valore));

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, scelti))
                .isInstanceOfSatisfying(DatiComunicazioneNonValidiException.class, e -> assertThat(e.campi())
                        .containsEntry(SollecitoLettura.CAMPO_DESTINATARI,
                                ServizioSollecitoLettura.MESSAGGIO_ILLEGGIBILE));
        verifyNoInteractions(archivio, eventi);
    }

    @Test
    @DisplayName("Un account mancante nell'elenco è un errore sul campo")
    void accountMancante() {
        List<String> scelti = new ArrayList<>();
        scelti.add(null);

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, scelti))
                .isInstanceOf(DatiComunicazioneNonValidiException.class);
        verifyNoInteractions(archivio, eventi);
    }

    @ParameterizedTest(name = "Un account {0} non sollecita e l'archivio non viene toccato")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    void soloIlBanco(RuoloUtente ruolo) {
        var attore = new IdentitaAutenticata(UUID.randomUUID(), ruolo);

        assertThatThrownBy(() -> servizio.sollecita(attore, comunicazione)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(archivio, eventi);
    }
}
