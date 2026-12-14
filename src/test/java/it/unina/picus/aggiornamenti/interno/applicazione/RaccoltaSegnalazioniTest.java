package it.unina.picus.aggiornamenti.interno.applicazione;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Segnali e transazione (#440): partono dopo il commit, mai con il rollback, mai fuori da una transazione con
 * {@code segnala}; i doppioni di una transazione si fondono e una transazione interna consegna al proprio commit.
 */
@Tag("unit")
@DisplayName("Raccolta dei segnali: dopo il commit, mai con il rollback")
class RaccoltaSegnalazioniTest {

    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);

    private final RegistroConnessioni registro = mock(RegistroConnessioni.class);
    private final RaccoltaSegnalazioni raccolta = new RaccoltaSegnalazioni(registro);
    private final TransactionTemplate transazione = new TransactionTemplate(new TransazioniDiProva());

    @Test
    @DisplayName("Con il commit i segnali della transazione partono insieme, senza doppioni")
    void consegnaDopoIlCommit() {
        UUID richiesta = UUID.randomUUID();

        transazione.executeWithoutResult(stato -> {
            raccolta.segnala(Argomento.RICHIESTE, richiesta, BANCO);
            raccolta.segnala(Argomento.RICHIESTE, richiesta, BANCO);
            raccolta.segnala(Argomento.NOTIFICHE, null, BANCO);
            verifyNoInteractions(registro);
        });

        assertThat(consegnate()).containsExactly(List.of(
                new Segnalazione(Argomento.RICHIESTE, richiesta, BANCO),
                new Segnalazione(Argomento.NOTIFICHE, null, BANCO)));
    }

    @Test
    @DisplayName("Con il rollback nessun segnale parte")
    void nienteConIlRollback() {
        transazione.executeWithoutResult(stato -> {
            raccolta.segnala(Argomento.RICHIESTE, UUID.randomUUID(), BANCO);
            stato.setRollbackOnly();
        });

        verify(registro, never()).consegna(any());
    }

    @Test
    @DisplayName("Fuori da una transazione segnala fallisce: un errore di cablaggio emerge nei test")
    void fuoriDaUnaTransazione() {
        assertThatThrownBy(() -> raccolta.segnala(Argomento.RICHIESTE, null, BANCO))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(registro);
    }

    @Test
    @DisplayName("Una modifica già salvata fuori da una transazione si segnala subito")
    void segnaleDiUnaModificaGiaSalvata() {
        UUID comunicazione = UUID.randomUUID();

        raccolta.segnalaSalvato(Argomento.COMUNICAZIONI, comunicazione, BANCO);

        assertThat(consegnate()).containsExactly(
                List.of(new Segnalazione(Argomento.COMUNICAZIONI, comunicazione, BANCO)));
    }

    @Test
    @DisplayName("Una transazione interna (REQUIRES_NEW) consegna al proprio commit anche se quella esterna si annulla")
    void transazioneInterna() {
        var interna = new TransactionTemplate(transazione.getTransactionManager());
        interna.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        UUID esterna = UUID.randomUUID();
        UUID dellInterna = UUID.randomUUID();

        transazione.executeWithoutResult(stato -> {
            raccolta.segnala(Argomento.RICHIESTE, esterna, BANCO);
            interna.executeWithoutResult(statoInterno -> raccolta.segnala(Argomento.RICHIESTE, dellInterna, BANCO));
            stato.setRollbackOnly();
        });

        assertThat(consegnate()).containsExactly(
                List.of(new Segnalazione(Argomento.RICHIESTE, dellInterna, BANCO)));
    }

    @Test
    @DisplayName("Un errore nella consegna non fa apparire fallito un comando già confermato")
    void erroreDopoIlCommit() {
        doThrow(new IllegalStateException("registro guasto")).when(registro).consegna(any());

        assertThatCode(() -> transazione.executeWithoutResult(
                stato -> raccolta.segnala(Argomento.RICHIESTE, null, BANCO))).doesNotThrowAnyException();
        verify(registro).consegna(any());
    }

    @SuppressWarnings("unchecked")
    private List<List<Segnalazione>> consegnate() {
        ArgumentCaptor<Collection<Segnalazione>> consegna = ArgumentCaptor.forClass(Collection.class);
        verify(registro, atLeastOnce()).consegna(consegna.capture());
        List<List<Segnalazione>> lotti = new ArrayList<>();
        consegna.getAllValues().forEach(lotto -> lotti.add(List.copyOf(lotto)));
        return lotti;
    }

    /** Gestore di transazioni senza risorse: basta alla sincronizzazione di Spring. */
    private static final class TransazioniDiProva extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected boolean isExistingTransaction(Object transazione) {
            return TransactionSynchronizationManager.isActualTransactionActive();
        }

        @Override
        protected void doBegin(Object transazione, TransactionDefinition definizione) {
            // nessuna risorsa da aprire
        }

        @Override
        protected Object doSuspend(Object transazione) {
            return transazione;
        }

        @Override
        protected void doResume(Object transazione, Object sospesa) {
            // nessuna risorsa da riprendere
        }

        @Override
        protected void doCommit(DefaultTransactionStatus stato) {
            // nessuna risorsa da confermare
        }

        @Override
        protected void doRollback(DefaultTransactionStatus stato) {
            // nessuna risorsa da annullare
        }
    }
}
