package it.unina.picus.aggiornamenti.interno.applicazione;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.utenze.api.RuoloUtente;

import jakarta.servlet.http.HttpSession;

/**
 * Un flusso aperto da una scheda del browser. Gli eventi si accodano in {@link InAttesa} e partono da un thread
 * dell'esecutore, mai da quello che li produce; ogni connessione ha al più un invio in corso, quindi un browser lento
 * non accumula memoria e non rallenta gli altri. Un errore di scrittura la toglie dal registro.
 */
public final class Connessione {

    private final Canale canale;
    private final UUID accountId;
    private final RuoloUtente ruolo;
    private final HttpSession sessione;
    private final Executor invii;
    private final Consumer<Connessione> alGuasto;

    private final InAttesa inAttesa = new InAttesa();
    private boolean inInvio;
    private boolean chiusa;

    Connessione(Canale canale, UUID accountId, RuoloUtente ruolo, HttpSession sessione, Executor invii,
            Consumer<Connessione> alGuasto) {
        this.canale = canale;
        this.accountId = accountId;
        this.ruolo = ruolo;
        this.sessione = sessione;
        this.invii = invii;
        this.alGuasto = alGuasto;
    }

    UUID accountId() {
        return accountId;
    }

    RuoloUtente ruolo() {
        return ruolo;
    }

    HttpSession sessione() {
        return sessione;
    }

    /** Identificativo attuale della sessione, che cambia per esempio allo sblocco delle impostazioni del Banco. */
    String sessioneId() {
        try {
            return sessione.getId();
        } catch (IllegalStateException invalidata) {
            return null;
        }
    }

    void accodaPronto() {
        accoda(InAttesa::aggiungiPronto);
    }

    void accodaBattito() {
        accoda(InAttesa::aggiungiBattito);
    }

    void accoda(Argomento argomento, UUID risorsaId) {
        accoda(attesa -> attesa.aggiungi(argomento, risorsaId));
    }

    /**
     * Invia {@code sostituito} dopo gli eventi già in attesa, poi chiude il flusso: il browser non lo riapre, così
     * due schede oltre il limite non si espellono a vicenda.
     */
    void congeda() {
        accoda(InAttesa::aggiungiSostituito);
    }

    /** Smette di inviare e chiude il flusso; le chiamate successive non hanno effetti. */
    void chiudi() {
        synchronized (this) {
            if (chiusa) {
                return;
            }
            chiusa = true;
        }
        canale.chiudi();
    }

    private void accoda(Consumer<InAttesa> aggiunta) {
        synchronized (this) {
            if (chiusa) {
                return;
            }
            aggiunta.accept(inAttesa);
            if (inInvio) {
                return;
            }
            inInvio = true;
        }
        try {
            invii.execute(this::svuota);
        } catch (RejectedExecutionException registroFermo) {
            alGuasto.accept(this);
        }
    }

    private void svuota() {
        List<Messaggio> lotto;
        while ((lotto = prossimoLotto()) != null) {
            try {
                canale.invia(lotto);
            } catch (IOException | RuntimeException scritturaFallita) {
                alGuasto.accept(this);
                return;
            }
            if (lotto.contains(Messaggio.SOSTITUITO)) {
                chiudi();
                return;
            }
        }
    }

    private synchronized List<Messaggio> prossimoLotto() {
        if (chiusa || inAttesa.vuota()) {
            inInvio = false;
            return null;
        }
        return inAttesa.estrai();
    }
}
