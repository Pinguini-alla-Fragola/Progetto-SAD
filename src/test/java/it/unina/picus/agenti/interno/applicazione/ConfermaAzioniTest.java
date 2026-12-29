package it.unina.picus.agenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import it.unina.picus.agenti.interno.applicazione.ConfermaAzioni.EsitoConferma;
import it.unina.picus.agenti.interno.applicazione.EsecutoreAzione.CampoAzione;
import it.unina.picus.agenti.interno.applicazione.EsecutoreAzione.DescrizioneAzione;
import it.unina.picus.agenti.interno.applicazione.ServizioImpostazioniAssistenti.StatoClient;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.agenti.interno.dominio.StatoAzione;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.comunicazioni.api.NotificheAssistentiApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

@DisplayName("Assistenti AI: conferma delle azioni, rifiuti dei moduli tradotti in frasi fisse")
@Tag("unit")
@Tag("task-611")
class ConfermaAzioniTest {

    private static final Instant ADESSO = Instant.parse("2026-12-13T09:00:00Z");
    private static final String COLLEGAMENTO = "c1";
    private static final String HOST = "assistente.example";

    private static final URI CLIENT = URI.create("https://assistente.example/c");

    private final ArchivioAzioni archivio = mock(ArchivioAzioni.class);
    private final ArchivioAssistenti assistenti = mock(ArchivioAssistenti.class);
    private final ServizioImpostazioniAssistenti impostazioni = mock(ServizioImpostazioniAssistenti.class);
    private final NotificheAssistentiApi notifiche = mock(NotificheAssistentiApi.class);
    private final IdentitaAutenticata attore = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
    private final Esecutore esecutore = new Esecutore();
    private ConfermaAzioni conferme;
    private AzionePreparata azione;

    @BeforeEach
    void prepara() {
        conferme = new ConfermaAzioni(archivio, assistenti, impostazioni, List.of(esecutore),
                Clock.fixed(ADESSO, ZoneOffset.UTC), TransactionOperations.withoutTransaction(), notifiche);
        azione = new AzionePreparata(UUID.randomUUID(), attore.accountId(), RuoloUtente.OPT, COLLEGAMENTO,
                TipoAzione.CONFERMA_LETTURA, Map.of(), ADESSO.minusSeconds(60),
                ADESSO.minusSeconds(60).plus(AzionePreparata.DURATA), StatoAzione.IN_ATTESA, null, null);
        when(archivio.azione(azione.id())).thenReturn(Optional.of(azione));
        when(archivio.avvia(azione.id(), attore.accountId(), RuoloUtente.OPT, HOST, ADESSO)).thenReturn(true);
        when(archivio.respingi(eq(azione.id()), any(), eq(ADESSO))).thenReturn(true);
        when(assistenti.collegamento(COLLEGAMENTO)).thenReturn(Optional.of(collegamento(null)));
        when(impostazioni.attivi(RuoloUtente.OPT)).thenReturn(true);
        when(impostazioni.statoClient(CLIENT)).thenReturn(StatoClient.AMMESSO);
    }

    @Test
    @DisplayName("Riuscita: l'esito è la frase dell'esecutore e l'azione è eseguita")
    void eseguita() {
        EsitoConferma esito = conferme.conferma(attore, azione.id(), Map.of());

        assertThat(esito.tipo()).isEqualTo(EsitoConferma.Tipo.ESEGUITA);
        assertThat(esito.stato()).isEqualTo(200);
        verify(archivio).concludi(azione.id(), StatoAzione.ESEGUITA, "Fatto.", ADESSO);
    }

    @Test
    @DisplayName("Ogni rifiuto del modulo diventa una frase fissa con il suo stato HTTP, senza il messaggio")
    void rifiuti() {
        Map<Supplier<RuntimeException>, Integer> attesi = Map.of(
                () -> new SecurityException("segreto"), 403,
                () -> new NoSuchElementException("segreto"), 500,
                () -> new IllegalStateException("segreto"), 500,
                () -> new IllegalArgumentException("segreto"), 500,
                () -> new UnsupportedOperationException("segreto"), 500,
                () -> new AzioneRespintaException(409, "Già fatto oggi."), 409);
        attesi.forEach((errore, stato) -> {
            esecutore.errore = errore;
            EsitoConferma esito = conferme.conferma(attore, azione.id(), Map.of());
            assertThat(esito.tipo()).isEqualTo(EsitoConferma.Tipo.NON_RIUSCITA);
            assertThat(esito.stato()).isEqualTo(stato);
            assertThat(esito.messaggio()).doesNotContain("segreto");
        });
        verify(archivio).respingi(azione.id(), "Già fatto oggi.", ADESSO);
    }

    @Test
    @DisplayName("Un campo da correggere lascia l'azione da confermare; i campi obbligatori e lunghi si controllano "
            + "prima")
    void campi() {
        esecutore.campi = List.of(new CampoAzione("luogo", "Luogo", "Dove.", true, 10, 1));

        assertThat(conferme.conferma(attore, azione.id(), Map.of("luogo", "  ")))
                .extracting(EsitoConferma::tipo, EsitoConferma::campo, EsitoConferma::messaggio)
                .containsExactly(EsitoConferma.Tipo.DA_CORREGGERE, "luogo", "Luogo: campo obbligatorio.");
        assertThat(conferme.conferma(attore, azione.id(), Map.of("luogo", "x".repeat(11))).messaggio())
                .isEqualTo("Luogo: al massimo 10 caratteri.");
        verify(archivio, never()).avvia(any(), any(), any(), any(), any());

        esecutore.errore = () -> new CampiAzioneNonValidiException("luogo", "Indica il luogo.");
        EsitoConferma esito = conferme.conferma(attore, azione.id(), Map.of("luogo", "Sede", "altro", "ignorato"));
        assertThat(esito.tipo()).isEqualTo(EsitoConferma.Tipo.DA_CORREGGERE);
        assertThat(esecutore.scritti).containsExactly(Map.entry("luogo", "Sede"));
        verify(archivio, never()).respingi(any(), any(), any());
    }

    @Test
    @DisplayName("Non si conferma un'azione d'altri, scollegata, del ruolo spento o già avviata")
    void nonConfermabile() {
        IdentitaAutenticata altro = new IdentitaAutenticata(UUID.randomUUID(), RuoloUtente.OPT);
        assertThat(conferme.conferma(altro, azione.id(), Map.of()).stato()).isEqualTo(404);
        assertThat(conferme.vista(altro, azione.id())).isEmpty();
        assertThat(conferme.annulla(altro, azione.id()).stato()).isEqualTo(404);

        when(impostazioni.attivi(RuoloUtente.OPT)).thenReturn(false);
        assertThat(conferme.vista(attore, azione.id()).orElseThrow().motivo()).contains("spento");
        assertThat(conferme.conferma(attore, azione.id(), Map.of()).stato()).isEqualTo(409);

        when(impostazioni.attivi(RuoloUtente.OPT)).thenReturn(true);
        when(assistenti.collegamento(COLLEGAMENTO)).thenReturn(Optional.of(collegamento(ADESSO)));
        assertThat(conferme.vista(attore, azione.id()).orElseThrow().motivo()).contains("scollegato");

        when(assistenti.collegamento(COLLEGAMENTO)).thenReturn(Optional.of(collegamento(null)));
        esecutore.descrizione = false;
        assertThat(conferme.vista(attore, azione.id()).orElseThrow().motivo()).contains("non sono più consultabili");

        esecutore.descrizione = true;
        when(archivio.avvia(azione.id(), attore.accountId(), RuoloUtente.OPT, HOST, ADESSO)).thenReturn(false);
        assertThat(conferme.conferma(attore, azione.id(), Map.of()).tipo())
                .isEqualTo(EsitoConferma.Tipo.NON_CONFERMABILE);
        verify(archivio, never()).concludi(eq(azione.id()), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = StatoClient.class, names = "AMMESSO", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Un assistente disattivato o tolto dal Banco non fa più confermare: l'azione resta in attesa e si "
            + "annulla")
    void assistenteDisattivato(StatoClient stato) {
        when(impostazioni.statoClient(CLIENT)).thenReturn(stato);
        when(archivio.annulla(eq(azione.id()), eq(attore.accountId()), any(), eq(ADESSO))).thenReturn(true);

        assertThat(conferme.vista(attore, azione.id()).orElseThrow().motivo())
                .contains("ha disattivato l'assistente");
        assertThat(conferme.conferma(attore, azione.id(), Map.of()).stato()).isEqualTo(409);
        verify(archivio, never()).avvia(any(), any(), any(), any(), any());
        verify(archivio, never()).respingi(any(), any(), any());

        assertThat(conferme.annulla(attore, azione.id()).tipo()).isEqualTo(EsitoConferma.Tipo.ANNULLATA);
    }

    @Test
    @DisplayName("L'attesa dei servizi esterni sta prima della transazione; se fallisce l'azione resta in attesa")
    void predisposizioneFuoriDallaTransazione() {
        boolean[] aperta = {false};
        List<String> passi = new ArrayList<>();
        TransactionOperations transazione = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> lavoro) {
                aperta[0] = true;
                try {
                    return lavoro.doInTransaction(new SimpleTransactionStatus());
                } finally {
                    aperta[0] = false;
                }
            }
        };
        EsecutoreAzione conAttesa = new Esecutore() {
            @Override
            public Supplier<Esito> predisponi(IdentitaAutenticata chi, AzionePreparata quale,
                    Map<String, String> campi) {
                passi.add("prepara, transazione " + aperta[0]);
                if (errore != null) {
                    throw errore.get();
                }
                return () -> {
                    passi.add("registra, transazione " + aperta[0]);
                    return Esito.eseguita("Fatto.");
                };
            }
        };
        ConfermaAzioni conTransazioni = new ConfermaAzioni(archivio, assistenti, impostazioni, List.of(conAttesa),
                Clock.fixed(ADESSO, ZoneOffset.UTC), transazione, notifiche);

        assertThat(conTransazioni.conferma(attore, azione.id(), Map.of()).stato()).isEqualTo(200);
        assertThat(passi).containsExactly("prepara, transazione false", "registra, transazione true");

        ((Esecutore) conAttesa).errore = () -> new CampiAzioneNonValidiException("preferenze", "Riprova tra poco.");
        assertThat(conTransazioni.conferma(attore, azione.id(), Map.of()).tipo())
                .isEqualTo(EsitoConferma.Tipo.DA_CORREGGERE);
        verify(archivio, times(1)).avvia(any(), any(), any(), any(), any());
        verify(archivio, never()).respingi(any(), any(), any());
    }

    @Test
    @DisplayName("Annullamento, elenco delle azioni in attesa e due esecutori dello stesso tipo")
    void annullamentoEdElenco() {
        when(archivio.annulla(eq(azione.id()), eq(attore.accountId()), any(), eq(ADESSO))).thenReturn(true);
        assertThat(conferme.annulla(attore, azione.id()).tipo()).isEqualTo(EsitoConferma.Tipo.ANNULLATA);
        when(archivio.annulla(eq(azione.id()), eq(attore.accountId()), any(), eq(ADESSO))).thenReturn(false);
        assertThat(conferme.annulla(attore, azione.id()).stato()).isEqualTo(409);

        AzionePreparata altroRuolo = new AzionePreparata(UUID.randomUUID(), attore.accountId(), RuoloUtente.BANCO,
                COLLEGAMENTO, TipoAzione.CONFERMA_LETTURA, Map.of(), ADESSO, ADESSO.plusSeconds(60),
                StatoAzione.IN_ATTESA, null, null);
        when(archivio.inAttesaDi(attore.accountId(), ADESSO)).thenReturn(List.of(azione, altroRuolo));
        assertThat(conferme.inAttesa(attore)).singleElement()
                .satisfies(voce -> assertThat(voce.assistente()).isEqualTo("Assistente di prova"));

        assertThatThrownBy(() -> new ConfermaAzioni(archivio, assistenti, impostazioni,
                List.of(esecutore, new Esecutore()), Clock.systemUTC(), TransactionOperations.withoutTransaction(), notifiche))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("L'annullamento e la chiusura della notifica stanno in una sola transazione: se la seconda fallisce "
            + "si annulla anche il primo")
    void annullamentoAtomico() {
        List<String> passi = new ArrayList<>();
        TransactionOperations transazione = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> lavoro) {
                passi.add("inizio");
                try {
                    T esito = lavoro.doInTransaction(new SimpleTransactionStatus());
                    passi.add("commit");
                    return esito;
                } catch (RuntimeException e) {
                    passi.add("rollback");
                    throw e;
                }
            }
        };
        when(archivio.annulla(eq(azione.id()), eq(attore.accountId()), any(), eq(ADESSO))).thenAnswer(chiamata -> {
            passi.add("annulla");
            return true;
        });
        doThrow(new IllegalStateException("notifiche ferme")).when(notifiche).concludiAzione(any(), any());
        ConfermaAzioni conTransazioni = new ConfermaAzioni(archivio, assistenti, impostazioni, List.of(esecutore),
                Clock.fixed(ADESSO, ZoneOffset.UTC), transazione, notifiche);

        assertThatThrownBy(() -> conTransazioni.annulla(attore, azione.id())).hasMessage("notifiche ferme");

        assertThat(passi).containsExactly("inizio", "annulla", "rollback");
    }

    @Test
    @DisplayName("Un'azione in attesa oltre la scadenza è scaduta; i parametri mancanti sono un errore del programma")
    void azionePreparata() {
        assertThat(azione.statoIl(azione.scadeIl().minusMillis(1))).isEqualTo(StatoAzione.IN_ATTESA);
        assertThat(azione.statoIl(azione.scadeIl())).isEqualTo(StatoAzione.SCADUTA);
        assertThat(StatoAzione.SCADUTA.conclusa()).isTrue();
        assertThat(StatoAzione.IN_CORSO.conclusa()).isFalse();
        assertThatThrownBy(() -> azione.parametro("richiesta")).isInstanceOf(IllegalStateException.class);
        AzionePreparata conParametro = new AzionePreparata(azione.id(), azione.accountId(), azione.ruolo(),
                COLLEGAMENTO, azione.tipo(), Map.of("richiesta", azione.id().toString()), azione.creataIl(),
                azione.scadeIl(), StatoAzione.ESEGUITA, ADESSO, "Fatto.");
        assertThat(conParametro.identificativo("richiesta")).isEqualTo(azione.id());
        assertThat(conParametro.statoIl(ADESSO.plusSeconds(3600))).isEqualTo(StatoAzione.ESEGUITA);
    }

    private Collegamento collegamento(Instant revocatoIl) {
        return new Collegamento(COLLEGAMENTO, attore.accountId(), RuoloUtente.OPT, 1, "https://assistente.example/c",
                "Assistente di prova", Set.of(Ambito.LETTURA, Ambito.AZIONI), ADESSO, null, ADESSO.plusSeconds(3600),
                revocatoIl);
    }

    /** Esecutore che descrive l'azione con i campi scelti dal test e fallisce con l'errore scelto. */
    private static class Esecutore implements EsecutoreAzione {

        private List<CampoAzione> campi = List.of();
        private boolean descrizione = true;
        Supplier<RuntimeException> errore;
        private Map<String, String> scritti;

        @Override
        public TipoAzione tipo() {
            return TipoAzione.CONFERMA_LETTURA;
        }

        @Override
        public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
            if (!descrizione) {
                throw new SecurityException();
            }
            return new DescrizioneAzione("Confermare?", List.of(), null, null, campi, null);
        }

        @Override
        public Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
            scritti = campi;
            if (errore != null) {
                throw errore.get();
            }
            return Esito.eseguita("Fatto.");
        }
    }
}
