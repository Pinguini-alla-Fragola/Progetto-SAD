package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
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
import java.util.Optional;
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

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni.NonConfermati;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RegolaDestinatari;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Promemoria del Banco a chi non ha letto, a tutti o agli account scelti con i filtri, con archivio, notifiche e coda
 * delle email simulati: il servizio blocca i non confermati e solo per loro rimette notifica e avviso email.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Promemoria a chi non ha letto: servizio")
class ServizioSollecitoLetturaTest {

    private static final Instant ORA = Instant.parse("2026-12-08T09:00:00Z");

    @Mock
    private ArchivioComunicazioni archivio;

    @Mock
    private ArchivioAvvisi notifiche;

    @Mock
    private CodaAvvisiEmail coda;

    @Mock
    private ApplicationEventPublisher eventi;

    @Mock
    private SegnalazioniApi segnalazioni;

    private SollecitoLettura servizio;
    private final UUID comunicazione = UUID.randomUUID();
    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);

    @BeforeEach
    void crea() {
        servizio = new ServizioSollecitoLettura(archivio, notifiche, coda, eventi, segnalazioni,
                Clock.fixed(ORA, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Il Banco sollecita con l'istante del server, sa quanti hanno avuto il promemoria e le email partono")
    void sollecita() {
        Set<UUID> nonConfermati = Set.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(archivio.bloccaChiNonHaLetto(comunicazione, null))
                .thenReturn(Optional.of(new NonConfermati(GenereComunicazione.COMUNICAZIONE, nonConfermati)));
        when(notifiche.sollecitaComunicazione(comunicazione, nonConfermati, TipoAvviso.COMUNICAZIONE_RICEVUTA, ORA))
                .thenReturn(3);

        assertThat(servizio.sollecita(banco, comunicazione, null)).isEqualTo(3);
        verify(coda).rimettiInCodaNonConfermati(comunicazione, nonConfermati, ORA);
        verify(eventi).publishEvent(new AvvisiEmailAccodati(comunicazione));
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(nonConfermati));
    }

    @Test
    @DisplayName("Se hanno già confermato tutti non ci sono email da far partire")
    void nessunoDaSollecitare() {
        when(archivio.bloccaChiNonHaLetto(comunicazione, null))
                .thenReturn(Optional.of(new NonConfermati(GenereComunicazione.COMUNICAZIONE, Set.of())));

        assertThat(servizio.sollecita(banco, comunicazione, null)).isZero();
        verifyNoInteractions(notifiche, coda, eventi, segnalazioni);
    }

    @Test
    @DisplayName("Comunicazione inesistente: RisorsaComunicazioniNonTrovataException")
    void inesistente() {
        when(archivio.bloccaChiNonHaLetto(comunicazione, null)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, null))
                .isInstanceOf(RisorsaComunicazioniNonTrovataException.class);
        verifyNoInteractions(notifiche, coda, eventi, segnalazioni);
    }

    @Test
    @DisplayName("Con gli account scelti il promemoria va solo a loro: identificativi letti una volta sola")
    void soloAgliScelti() {
        UUID primo = UUID.randomUUID();
        UUID secondo = UUID.randomUUID();
        when(archivio.bloccaChiNonHaLetto(comunicazione, Set.of(primo, secondo)))
                .thenReturn(Optional.of(new NonConfermati(GenereComunicazione.PROMEMORIA, Set.of(primo, secondo))));
        when(notifiche.sollecitaComunicazione(comunicazione, Set.of(primo, secondo), TipoAvviso.PROMEMORIA_RICEVUTO,
                ORA)).thenReturn(2);

        int sollecitati = servizio.sollecita(banco, comunicazione,
                List.of(primo.toString(), " " + secondo + " ", primo.toString()));

        assertThat(sollecitati).isEqualTo(2);
        verify(archivio, never()).bloccaChiNonHaLetto(comunicazione, null);
        verify(coda).rimettiInCodaNonConfermati(comunicazione, Set.of(primo, secondo), ORA);
        verify(eventi).publishEvent(new AvvisiEmailAccodati(comunicazione));
    }

    @Test
    @DisplayName("Se tra gli scelti hanno già confermato tutti, zero e nessuna email")
    void sceltiGiaConfermati() {
        UUID scelto = UUID.randomUUID();
        when(archivio.bloccaChiNonHaLetto(comunicazione, Set.of(scelto)))
                .thenReturn(Optional.of(new NonConfermati(GenereComunicazione.COMUNICAZIONE, Set.of())));

        assertThat(servizio.sollecita(banco, comunicazione, List.of(scelto.toString()))).isZero();
        verify(notifiche, never()).sollecitaComunicazione(any(), anySet(), any(), any());
        verifyNoInteractions(coda, eventi, segnalazioni);
    }

    @Test
    @DisplayName("Con gli account scelti, una comunicazione inesistente resta RisorsaComunicazioniNonTrovataException")
    void sceltiComunicazioneInesistente() {
        UUID scelto = UUID.randomUUID();
        when(archivio.bloccaChiNonHaLetto(comunicazione, Set.of(scelto))).thenReturn(Optional.empty());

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
        verifyNoInteractions(archivio, notifiche, coda, eventi, segnalazioni);
    }

    @ParameterizedTest(name = "Account non riconosciuto «{0}»: errore sul campo, senza ripetere il valore")
    @ValueSource(strings = {"", "non-un-id", "123"})
    void accountIlleggibile(String valore) {
        List<String> scelti = new ArrayList<>(Arrays.asList(UUID.randomUUID().toString(), valore));

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, scelti))
                .isInstanceOfSatisfying(DatiComunicazioneNonValidiException.class, e -> assertThat(e.campi())
                        .containsEntry(SollecitoLettura.CAMPO_DESTINATARI,
                                ServizioSollecitoLettura.MESSAGGIO_ILLEGGIBILE));
        verifyNoInteractions(archivio, notifiche, coda, eventi, segnalazioni);
    }

    @Test
    @DisplayName("Un account mancante nell'elenco è un errore sul campo")
    void accountMancante() {
        List<String> scelti = new ArrayList<>();
        scelti.add(null);

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, scelti))
                .isInstanceOf(DatiComunicazioneNonValidiException.class);
        verifyNoInteractions(archivio, notifiche, coda, eventi, segnalazioni);
    }

    @ParameterizedTest(name = "Un account {0} non sollecita e l'archivio non viene toccato")
    @EnumSource(value = RuoloUtente.class, names = {"OPT", "OPERATORE"})
    void soloIlBanco(RuoloUtente ruolo) {
        var attore = new IdentitaAutenticata(UUID.randomUUID(), ruolo);

        assertThatThrownBy(() -> servizio.sollecita(attore, comunicazione, null)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(archivio, notifiche, coda, eventi, segnalazioni);
    }

    @Test
    @DisplayName("Chi ha avuto un promemoria nelle 24 ore è escluso; gli altri lo ricevono")
    void escludeISollecitatiDiRecente() {
        UUID recente = UUID.randomUUID();
        UUID altro = UUID.randomUUID();
        when(archivio.bloccaChiNonHaLetto(comunicazione, null))
                .thenReturn(Optional.of(new NonConfermati(GenereComunicazione.COMUNICAZIONE, Set.of(recente, altro))));
        when(notifiche.sollecitatiDal(comunicazione, Set.of(recente, altro), ORA.minus(java.time.Duration.ofHours(24))))
                .thenReturn(Set.of(recente));
        when(notifiche.sollecitaComunicazione(comunicazione, Set.of(altro), TipoAvviso.COMUNICAZIONE_RICEVUTA, ORA))
                .thenReturn(1);

        assertThat(servizio.sollecita(banco, comunicazione, null)).isEqualTo(1);
        verify(coda).rimettiInCodaNonConfermati(comunicazione, Set.of(altro), ORA);
        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(altro));
    }

    @Test
    @DisplayName("Se li hanno avuti tutti nelle 24 ore il promemoria è rifiutato e non parte nulla")
    void rifiutaIlPromemoriaRavvicinato() {
        Set<UUID> nonConfermati = Set.of(UUID.randomUUID(), UUID.randomUUID());
        when(archivio.bloccaChiNonHaLetto(comunicazione, null))
                .thenReturn(Optional.of(new NonConfermati(GenereComunicazione.PROMEMORIA, nonConfermati)));
        when(notifiche.sollecitatiDal(comunicazione, nonConfermati, ORA.minus(java.time.Duration.ofHours(24))))
                .thenReturn(nonConfermati);

        assertThatThrownBy(() -> servizio.sollecita(banco, comunicazione, null))
                .isInstanceOf(PromemoriaRavvicinatoException.class)
                .hasMessage(PromemoriaRavvicinatoException.MESSAGGIO_RAVVICINATO);
        verify(notifiche, never()).sollecitaComunicazione(any(), anySet(), any(), any());
        verifyNoInteractions(coda, eventi, segnalazioni);
    }
}
