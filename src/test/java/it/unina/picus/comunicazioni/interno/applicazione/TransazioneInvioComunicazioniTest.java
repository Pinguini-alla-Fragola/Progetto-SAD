package it.unina.picus.comunicazioni.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.NuovaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.ValidatoreComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.AccountSintetico;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;

/** I controlli dell'invio avvengono prima di aprire la transazione di scrittura. */
@Tag("unit")
@DisplayName("Transazione dell'invio di una comunicazione")
class TransazioneInvioComunicazioniTest {

    private final List<String> eventi = new ArrayList<>();
    private final UtenzeApi utenze = mock(UtenzeApi.class);
    private final ArchivioComunicazioni archivio = mock(ArchivioComunicazioni.class);
    private final ArchivioAvvisi notifiche = mock(ArchivioAvvisi.class);
    private final CodaAvvisiEmail coda = mock(CodaAvvisiEmail.class);
    private final IdentitaAutenticata banco = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.BANCO);
    private ServizioInvioComunicazioni servizio;

    @BeforeEach
    void crea() {
        var validatore = new ValidatoreComunicazione(List.of((bozza, errori) -> eventi.add("controlli")));
        ApplicationEventPublisher pubblicazioni = evento -> eventi.add(
                evento instanceof NotificheRegistrate ? "notifiche ai dispositivi" : "avvisi accodati");
        var destinatari = new DestinatariComunicazione(utenze, mock(NomiAccountApi.class));
        servizio = new ServizioInvioComunicazioni(validatore, destinatari, archivio, notifiche, coda, mock(SegnalazioniApi.class), pubblicazioni,
                Clock.fixed(Instant.parse("2026-11-22T10:00:00Z"), ZoneOffset.UTC),
                new TransazioniRegistrate());
    }

    @Test
    @DisplayName("Controlli fuori transazione, destinatari e registrazione dentro")
    void ordineDeiPassi() {
        when(utenze.elencoAccountAttivi(RuoloUtente.OPT)).thenAnswer(invocazione -> {
            eventi.add("destinatari");
            return List.of(new AccountSintetico(UUID.randomUUID(), "OPT sintetica", RuoloUtente.OPT,
                    StatoUtenza.ATTIVO));
        });
        doAnswer(invocazione -> eventi.add("registra")).when(archivio).registra(any(NuovaComunicazione.class));
        doAnswer(invocazione -> eventi.add("notifiche")).when(notifiche)
                .registraComunicazione(any(), anySet(), any(), any());
        doAnswer(invocazione -> eventi.add("coda email")).when(coda).accoda(any(), anySet(), any());

        var inviata = servizio.invia(banco, comando());

        assertThat(inviata.destinatari()).isEqualTo(1);
        assertThat(eventi).containsExactly("controlli", "apertura", "destinatari", "registra", "notifiche",
                "coda email", "avvisi accodati", "notifiche ai dispositivi", "conferma");
    }

    @Test
    @DisplayName("Senza destinatari attivi la transazione si annulla e nulla viene registrato")
    void senzaDestinatari() {
        when(utenze.elencoAccountAttivi(RuoloUtente.OPT)).thenReturn(List.of());

        assertThatThrownBy(() -> servizio.invia(banco, comando()))
                .isInstanceOf(DatiComunicazioneNonValidiException.class);
        assertThat(eventi).containsExactly("controlli", "apertura", "annullamento");
        verifyNoInteractions(archivio, notifiche, coda);
    }

    private static ComandoInvioComunicazione comando() {
        return new ComandoInvioComunicazione("Titolo sintetico", "Contenuto sintetico", "TUTTE_LE_OPT", null,
                List.of(), null);
    }

    /** Gestore delle transazioni che registra apertura, conferma e annullamento tra gli eventi del test. */
    private final class TransazioniRegistrate implements PlatformTransactionManager {

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definizione) {
            eventi.add("apertura");
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus stato) {
            eventi.add("conferma");
        }

        @Override
        public void rollback(TransactionStatus stato) {
            eventi.add("annullamento");
        }
    }
}
