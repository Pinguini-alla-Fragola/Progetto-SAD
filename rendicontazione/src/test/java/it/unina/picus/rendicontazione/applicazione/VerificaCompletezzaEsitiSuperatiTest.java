package it.unina.picus.rendicontazione.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.rendicontazione.dominio.ArchivioSchede;
import it.unina.picus.rendicontazione.dominio.Completezza;
import it.unina.picus.rendicontazione.dominio.Completezza.Passaggio;
import it.unina.picus.rendicontazione.dominio.CompletezzeTrimestri;
import it.unina.picus.rendicontazione.dominio.FinestreRettifica;
import it.unina.picus.rendicontazione.dominio.StatoCompletezza;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.dominio.UtenzeNonDisponibiliException;

/**
 * Esiti superati e ordine dei lock della verifica di completezza, senza thread: la lettura degli operatori attivi della
 * verifica A fa partire e concludere per intero la verifica B prima di rispondere, così l'ordine A parte, B registra,
 * A finisce è sempre lo stesso.
 */
@DisplayName("Verifica di completezza: esiti superati e un lock per transazione")
class VerificaCompletezzaEsitiSuperatiTest {

    private static final Trimestre T1 = new Trimestre(2026, 1);
    private static final Trimestre T2 = new Trimestre(2026, 2);
    private static final Trimestre T3 = new Trimestre(2026, 3);
    private static final UUID OPERATORE = UUID.randomUUID();
    private static final Instant PARTENZA = Instant.parse("2026-12-12T01:00:00Z");

    private final CompletezzeInMemoria completezze = new CompletezzeInMemoria();
    private final TransazioniContate transazioni = new TransazioniContate();
    private final OrologioCheAvanza orologio = new OrologioCheAvanza();
    private final ArchivioSchede archivio = mock(ArchivioSchede.class);
    private final EventiRendicontazione eventi = mock(EventiRendicontazione.class);
    private Supplier<Set<UUID>> attivi = () -> Set.of(OPERATORE);
    private VerificaCompletezza verifica;

    @BeforeEach
    void prepara() {
        for (Trimestre trimestre : List.of(T1, T2, T3)) {
            when(archivio.autoriDelTrimestre(trimestre, TipoScheda.OPERATORE)).thenReturn(Set.of(OPERATORE));
        }
        verifica = new VerificaCompletezza(completezze, archivio, mock(FinestreRettifica.class), () -> attivi.get(),
                eventi, mock(CalendarioMonitoraggio.class), orologio, transazioni);
    }

    @AfterEach
    void chiudi() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("A parte, B registra COMPLETO con dati più recenti, A non ha risposta da Utenze: resta COMPLETO")
    void erroreDopoUnEsitoPiuRecente() {
        AtomicInteger letture = new AtomicInteger();
        attivi = () -> {
            if (letture.incrementAndGet() == 1) {
                verifica.verifica(List.of(T2));
                throw new UtenzeNonDisponibiliException("Utenze non ha risposto ad A", null);
            }
            return Set.of(OPERATORE);
        };

        verifica.verifica(List.of(T2));

        Completezza registrata = completezze.righe.get(T2);
        assertThat(registrata.stato()).isEqualTo(StatoCompletezza.COMPLETO);
        assertThat(registrata.progressivo()).isEqualTo(1);
        assertThat(registrata.verificatoIl()).isEqualTo(PARTENZA.plusSeconds(2));
        assertThat(letture).hasValue(2);
        verify(eventi, times(1)).trimestre(eq(Passaggio.COMPLETATO), any());
    }

    @Test
    @DisplayName("Senza un esito più recente, la verifica senza risposta rimette il trimestre in attesa coi suoi numeri")
    void erroreSenzaEsitiPiuRecenti() {
        completezze.righe.put(T2, new Completezza(T2, StatoCompletezza.COMPLETO, 1, 1, 1, PARTENZA.minusSeconds(60)));
        attivi = () -> {
            throw new UtenzeNonDisponibiliException("Utenze giù", null);
        };

        verifica.verifica(List.of(T2));

        assertThat(completezze.righe.get(T2)).isEqualTo(
                new Completezza(T2, StatoCompletezza.IN_ATTESA_DI_VERIFICA, 1, 1, 1, PARTENZA.minusSeconds(60)));
        verify(eventi, never()).trimestre(any(), any());
    }

    @Test
    @DisplayName("Con Utenze giù ogni trimestre si rimette in attesa in una transazione sua, dal più vecchio")
    void unLockPerTransazioneNelRamoDiErrore() {
        attivi = () -> {
            throw new UtenzeNonDisponibiliException("Utenze giù", null);
        };

        verifica.verifica(List.of(T3, T1, T2));

        assertThat(transazioni.bloccatiPerTransazione).containsExactly(List.of(T1), List.of(T2), List.of(T3));
        assertThat(completezze.righe.values()).extracting(Completezza::stato)
                .containsOnly(StatoCompletezza.IN_ATTESA_DI_VERIFICA);
    }

    @Test
    @DisplayName("Con Utenze disponibile ogni trimestre si registra in una transazione sua, dal più vecchio")
    void unLockPerTransazioneNelRamoRiuscito() {
        verifica.verifica(List.of(T3, T1, T2));

        assertThat(transazioni.bloccatiPerTransazione).containsExactly(List.of(T1), List.of(T2), List.of(T3));
        assertThat(completezze.righe.values()).extracting(Completezza::stato).containsOnly(StatoCompletezza.COMPLETO);
    }

    @Test
    @DisplayName("Il comando segna i trimestri nello stesso ordine della verifica, dal più vecchio")
    void comandoBloccaDalPiuVecchio() {
        TransactionSynchronizationManager.initSynchronization();

        verifica.dopoIlCommit(List.of(T3, T1, T2));

        assertThat(completezze.ordineDeiBlocchi).containsExactly(T1, T2, T3);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
    }

    /** Righe di completezza in memoria; ogni blocco si annota nella transazione aperta. */
    private final class CompletezzeInMemoria implements CompletezzeTrimestri {

        private final Map<Trimestre, Completezza> righe = new HashMap<>();
        private final List<Trimestre> ordineDeiBlocchi = new ArrayList<>();

        @Override
        public Completezza blocca(Trimestre trimestre) {
            ordineDeiBlocchi.add(trimestre);
            transazioni.blocca(trimestre);
            return righe.getOrDefault(trimestre, Completezza.iniziale(trimestre));
        }

        @Override
        public void salva(Completezza completezza) {
            righe.put(completezza.trimestre(), completezza);
        }

        @Override
        public Optional<Completezza> di(Trimestre trimestre) {
            return Optional.ofNullable(righe.get(trimestre));
        }

        @Override
        public List<Trimestre> registrati() {
            return List.copyOf(righe.keySet());
        }

        @Override
        public List<Trimestre> inAttesa() {
            return righe.values().stream().filter(riga -> riga.stato() == StatoCompletezza.IN_ATTESA_DI_VERIFICA)
                    .map(Completezza::trimestre).toList();
        }
    }

    /** Transazioni finte che ricordano quali righe ha bloccato ciascuna. */
    private static final class TransazioniContate implements PlatformTransactionManager {

        private final List<List<Trimestre>> bloccatiPerTransazione = new ArrayList<>();
        private List<Trimestre> aperta;

        void blocca(Trimestre trimestre) {
            if (aperta != null) {
                aperta.add(trimestre);
            }
        }

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definizione) {
            aperta = new ArrayList<>();
            bloccatiPerTransazione.add(aperta);
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus stato) {
            aperta = null;
        }

        @Override
        public void rollback(TransactionStatus stato) {
            aperta = null;
        }
    }

    /** Orologio che avanza di un secondo a ogni lettura: ogni verifica parte dopo quella prima. */
    private static final class OrologioCheAvanza extends Clock {

        private Instant adesso = PARTENZA;

        @Override
        public Instant instant() {
            adesso = adesso.plusSeconds(1);
            return adesso;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }
}
