package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoAvviso;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche;
import it.unina.picus.shared.AccessoNegatoException;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Test di unità della #385 sul servizio del centro notifiche (story #382, criteri 1, 3, 4 e 7), con archivio e
 * segnalazioni sostituiti da mock e orologio fermo.
 *
 * Classi di equivalenza sull'identità (valida, assente, senza account, senza ruolo), sull'esito della lettura (notifica
 * propria, altrui o inesistente) e sul limite di «Segna tutte come lette» (assente, nel passato, uguale a ora, nel
 * futuro). Ogni operazione passa all'archivio solo l'account in sessione: il servizio non ha modo di raggiungere le
 * notifiche di un altro account.
 */
@ExtendWith(MockitoExtension.class)
@Tag("task-385")
@Tag("unit")
@DisplayName("#385 Servizio del centro notifiche")
class ServizioNotificheTest {

    private static final Instant ORA = Instant.parse("2026-12-10T09:00:00Z");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-4000-8000-000000000385");
    private static final IdentitaAutenticata OPT = new IdentitaAutenticata(ACCOUNT, RuoloUtente.OPT);
    private static final FiltroNotifiche NON_LETTE = new FiltroNotifiche(null, true);

    @Mock
    private ArchivioNotifiche archivio;
    @Mock
    private SegnalazioniApi segnalazioni;

    private ServizioNotifiche servizio;

    @BeforeEach
    void crea() {
        servizio = new ServizioNotifiche(archivio, segnalazioni, Clock.fixed(ORA, ZoneOffset.UTC));
    }

    private static Notifica notifica(int minutiFa) {
        return new Notifica(UUID.randomUUID(), TipoAvviso.RICHIESTA_RIFIUTATA, CategoriaNotifica.RICHIESTE,
            ORA.minusSeconds(60L * minutiFa), null, UUID.randomUUID(), null, null, null, null,
            "Accoglienza e ascolto", "napoli");
    }

    static Stream<IdentitaAutenticata> identitaNonValide() {
        return Stream.of(null, new IdentitaAutenticata(null, RuoloUtente.OPT), new IdentitaAutenticata(ACCOUNT, null));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("identitaNonValide")
    @DisplayName("Senza un'identità verificata ogni operazione è negata e l'archivio non è toccato")
    void identitaObbligatoria(IdentitaAutenticata attore) {
        assertThatThrownBy(() -> servizio.elenco(attore, FiltroNotifiche.TUTTE, Paginazione.PRIMA))
            .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.nonLette(attore)).isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.segnaLetta(attore, UUID.randomUUID()))
            .isInstanceOf(AccessoNegatoException.class);
        assertThatThrownBy(() -> servizio.segnaTutteLette(attore, null, null))
            .isInstanceOf(AccessoNegatoException.class);
        verifyNoInteractions(archivio, segnalazioni);
    }

    @Test
    @DisplayName("L'elenco legge le notifiche del solo account in sessione, con il filtro scelto e nell'ordine dell'archivio")
    void elenco() {
        FiltroNotifiche filtro = new FiltroNotifiche(CategoriaNotifica.RICHIESTE, true);
        Paginazione pagina = new Paginazione(0, 20);
        List<Notifica> lette = List.of(notifica(1), notifica(5), notifica(9));
        when(archivio.elenco(ACCOUNT, filtro, pagina)).thenReturn(lette);

        Pagina<Notifica> risultato = servizio.elenco(OPT, filtro, pagina);

        assertThat(risultato.elementi()).containsExactlyElementsOf(lette);
        assertThat(risultato.totale()).isEqualTo(3);
        verify(archivio).elenco(ACCOUNT, filtro, pagina);
    }

    @Test
    @DisplayName("Con una pagina piena il totale viene contato con lo stesso account e lo stesso filtro")
    void elencoConConteggio() {
        Paginazione pagina = new Paginazione(1, 2);
        when(archivio.elenco(ACCOUNT, FiltroNotifiche.TUTTE, pagina)).thenReturn(List.of(notifica(3), notifica(4)));
        when(archivio.conta(ACCOUNT, FiltroNotifiche.TUTTE)).thenReturn(7L);

        Pagina<Notifica> risultato = servizio.elenco(OPT, FiltroNotifiche.TUTTE, pagina);

        assertThat(risultato.totale()).isEqualTo(7);
        assertThat(risultato.pagina()).isEqualTo(1);
        assertThat(risultato.dimensione()).isEqualTo(2);
    }

    @Test
    @DisplayName("Il contatore conta le sole non lette di ogni categoria dell'account")
    void contatore() {
        when(archivio.conta(ACCOUNT, NON_LETTE)).thenReturn(4L);

        assertThat(servizio.nonLette(OPT)).isEqualTo(4);
        verify(archivio).conta(ACCOUNT, NON_LETTE);
    }

    @Test
    @DisplayName("Aprire una notifica propria la segna letta all'istante dell'orologio e avvisa le altre schede")
    void segnaLetta() {
        UUID notifica = UUID.randomUUID();
        when(archivio.segnaLetta(ACCOUNT, notifica, ORA)).thenReturn(true);

        assertThat(servizio.segnaLetta(OPT, notifica)).isTrue();

        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(ACCOUNT));
    }

    @Test
    @DisplayName("Una notifica altrui o inesistente non si segna e nessuna scheda viene avvisata")
    void segnaLettaAltrui() {
        UUID altrui = UUID.randomUUID();
        when(archivio.segnaLetta(ACCOUNT, altrui, ORA)).thenReturn(false);

        assertThat(servizio.segnaLetta(OPT, altrui)).isFalse();

        verify(archivio).segnaLetta(ACCOUNT, altrui, ORA);
        verifyNoInteractions(segnalazioni);
    }

    @Test
    @DisplayName("«Segna tutte come lette» senza limite arriva a ora, solo sulle non lette dell'account")
    void segnaTutteSenzaLimite() {
        when(archivio.segnaTutteLette(ACCOUNT, NON_LETTE, ORA, ORA)).thenReturn(3);

        assertThat(servizio.segnaTutteLette(OPT, null, null)).isEqualTo(3);

        verify(segnalazioni).segnala(Argomento.NOTIFICHE, null, Destinatari.account(ACCOUNT));
    }

    @Test
    @DisplayName("Con un limite nel passato restano non lette le notifiche arrivate dopo l'ultima lettura dell'elenco")
    void segnaTutteConLimitePassato() {
        Instant fino = ORA.minusSeconds(30);
        FiltroNotifiche richieste = new FiltroNotifiche(CategoriaNotifica.RICHIESTE, true);
        when(archivio.segnaTutteLette(ACCOUNT, richieste, fino, ORA)).thenReturn(1);

        assertThat(servizio.segnaTutteLette(OPT, CategoriaNotifica.RICHIESTE, fino)).isEqualTo(1);

        verify(archivio).segnaTutteLette(ACCOUNT, richieste, fino, ORA);
    }

    @Test
    @DisplayName("Valori limite del limite: uguale a ora resta ora, un istante dopo viene riportato a ora")
    void segnaTutteLimiteFuturo() {
        when(archivio.segnaTutteLette(eq(ACCOUNT), eq(NON_LETTE), any(), eq(ORA))).thenReturn(0);

        servizio.segnaTutteLette(OPT, null, ORA);
        servizio.segnaTutteLette(OPT, null, ORA.plusNanos(1));
        servizio.segnaTutteLette(OPT, null, ORA.plusSeconds(86_400));

        verify(archivio, times(3)).segnaTutteLette(ACCOUNT, NON_LETTE, ORA, ORA);
        verify(archivio, never()).segnaTutteLette(any(), any(), eq(ORA.plusNanos(1)), any());
    }

    @Test
    @DisplayName("Se non c'era niente da segnare nessuna scheda viene avvisata")
    void segnaTutteSenzaNonLette() {
        when(archivio.segnaTutteLette(ACCOUNT, NON_LETTE, ORA, ORA)).thenReturn(0);

        assertThat(servizio.segnaTutteLette(OPT, null, null)).isZero();

        verifyNoInteractions(segnalazioni);
    }

    @Test
    @DisplayName("«Segna tutte come lette» lavora sempre e solo sulle non lette, qualunque categoria si scelga")
    void segnaTutteSoloNonLette() {
        for (CategoriaNotifica categoria : CategoriaNotifica.values()) {
            when(archivio.segnaTutteLette(eq(ACCOUNT), eq(new FiltroNotifiche(categoria, true)), eq(ORA), eq(ORA)))
                .thenReturn(0);
            servizio.segnaTutteLette(OPT, categoria, null);
        }
        verify(archivio, never()).segnaTutteLette(any(), argThat(filtro -> filtro != null && !filtro.soloNonLette()),
            any(), any());
        verify(archivio, never()).elenco(any(), any(), any());
        verify(archivio, never()).conta(any(), any());
        verify(archivio, never()).segnaLetta(any(), any(), any());
    }
}
