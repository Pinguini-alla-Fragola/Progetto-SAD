package it.unina.picus.parita;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;

import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.utenze.api.RuoloUtente;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Segnali SSE che PICUS consegna durante lo scenario, letti dalla spia di {@link SegnalazioniApi}. Come la raccolta
 * vera, un segnale chiesto in una transazione conta solo dopo il commit e i doppioni della stessa transazione si
 * fondono; un segnale già salvato conta subito. Sul percorso remoto i segnali delle schede e delle regole arrivano dal
 * consumatore della coda, dopo la risposta HTTP: per questo il confronto usa l'insieme ordinato di tutto lo scenario e
 * {@link #attendi(int, Duration)} aspetta che arrivino.
 */
final class SegnaliRegistrati {

    /** Pausa senza segnali nuovi dopo cui la raccolta si considera ferma. */
    private static final Duration QUIETE = Duration.ofSeconds(2);

    private final List<Segnale> consegnati = new CopyOnWriteArrayList<>();

    private SegnaliRegistrati() {
    }

    /**
     * Collega la raccolta alla spia: le chiamate vere proseguono, la raccolta ne prende nota.
     *
     * @param spia bean {@link SegnalazioniApi} avvolto da {@code @MockitoSpyBean}
     * @return la raccolta, vuota
     */
    static SegnaliRegistrati su(SegnalazioniApi spia) {
        SegnaliRegistrati registrati = new SegnaliRegistrati();
        doAnswer(chiamata -> {
            Object esito = chiamata.callRealMethod();
            registrati.alCommit(segnale(chiamata.getArgument(0), chiamata.getArgument(1), chiamata.getArgument(2)));
            return esito;
        }).when(spia).segnala(any(), any(), any());
        doAnswer(chiamata -> {
            Object esito = chiamata.callRealMethod();
            registrati.consegnati.add(segnale(chiamata.getArgument(0), chiamata.getArgument(1),
                    chiamata.getArgument(2)));
            return esito;
        }).when(spia).segnalaSalvato(any(), any(), any());
        return registrati;
    }

    /** {@return quanti segnali sono stati consegnati finora} */
    int quanti() {
        return consegnati.size();
    }

    /**
     * Aspetta che i segnali consegnati siano almeno {@code attesi}, al massimo per {@code massimo}, poi che per
     * {@link #QUIETE} non ne arrivino altri. Allo scadere non fallisce: il confronto mostra cosa manca.
     *
     * @param attesi segnali attesi, quelli del percorso locale
     * @param massimo attesa massima
     */
    void attendi(int attesi, Duration massimo) {
        if (consegnati.size() < attesi) {
            try {
                Awaitility.await().atMost(massimo).pollInterval(Duration.ofMillis(200))
                        .until(() -> consegnati.size() >= attesi);
            } catch (ConditionTimeoutException scaduta) {
                // Il confronto riporta i segnali mancanti.
            }
        }
        int visti;
        do {
            visti = consegnati.size();
            LockSupport.parkNanos(QUIETE.toNanos());
        } while (consegnati.size() != visti);
    }

    /**
     * @param normalizzatore normalizzatore dello scenario
     * @return i segnali come oggetti JSON, ordinati per testo
     */
    ArrayNode json(NormalizzatoreParita normalizzatore) {
        JsonNodeFactory nodi = JsonNodeFactory.instance;
        List<ObjectNode> oggetti = new ArrayList<>();
        for (Segnale segnale : consegnati) {
            ObjectNode oggetto = nodi.objectNode();
            oggetto.put("argomento", segnale.argomento().name());
            oggetto.put("risorsa", normalizzatore.id(segnale.risorsa()));
            ArrayNode ruoli = oggetto.putArray("ruoli");
            segnale.ruoli().stream().map(RuoloUtente::name).sorted().forEach(ruoli::add);
            ArrayNode account = oggetto.putArray("account");
            normalizzatore.idOrdinati(segnale.account()).forEach(account::add);
            oggetti.add(oggetto);
        }
        oggetti.sort(Comparator.comparing(ObjectNode::toString));
        ArrayNode elenco = nodi.arrayNode();
        oggetti.forEach(elenco::add);
        return elenco;
    }

    private void alCommit(Segnale segnale) {
        for (TransactionSynchronization sincronizzazione : TransactionSynchronizationManager.getSynchronizations()) {
            if (sincronizzazione instanceof Raccolta raccolta && raccolta.registrati() == this) {
                raccolta.segnali().add(segnale);
                return;
            }
        }
        Raccolta nuova = new Raccolta(this, new LinkedHashSet<>());
        nuova.segnali().add(segnale);
        TransactionSynchronizationManager.registerSynchronization(nuova);
    }

    private static Segnale segnale(Argomento argomento, UUID risorsa, Destinatari destinatari) {
        return new Segnale(argomento, risorsa, Set.copyOf(destinatari.ruoli()), Set.copyOf(destinatari.account()));
    }

    /**
     * Segnale consegnato.
     *
     * @param argomento cosa rileggere
     * @param risorsa risorsa cambiata, {@code null} per tutto l'argomento
     * @param ruoli ruoli destinatari
     * @param account account destinatari
     */
    record Segnale(Argomento argomento, UUID risorsa, Set<RuoloUtente> ruoli, Set<UUID> account) {}

    /** Segnali di una transazione, presi in nota al commit. */
    private record Raccolta(SegnaliRegistrati registrati, Set<Segnale> segnali) implements TransactionSynchronization {

        @Override
        public void afterCommit() {
            registrati.consegnati.addAll(segnali);
        }
    }
}
