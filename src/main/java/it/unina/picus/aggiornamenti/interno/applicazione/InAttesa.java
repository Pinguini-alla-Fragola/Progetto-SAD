package it.unina.picus.aggiornamenti.interno.applicazione;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import it.unina.picus.aggiornamenti.api.Argomento;

/**
 * Eventi di una connessione non ancora scritti. Si fondono: al più un segnale per argomento, che perde
 * l'identificativo quando arrivano risorse diverse (il browser allora rilegge tutto l'argomento). La memoria resta
 * limitata dal numero di argomenti, qualunque sia la velocità del browser. Non è sincronizzata: la protegge la
 * connessione.
 */
final class InAttesa {

    private boolean pronto;
    private boolean battito;
    private boolean sostituito;
    private final Map<Argomento, UUID> segnali = new EnumMap<>(Argomento.class);

    void aggiungiPronto() {
        pronto = true;
    }

    void aggiungiBattito() {
        battito = true;
    }

    void aggiungiSostituito() {
        sostituito = true;
    }

    void aggiungi(Argomento argomento, UUID risorsaId) {
        if (!segnali.containsKey(argomento)) {
            segnali.put(argomento, risorsaId);
        } else if (!Objects.equals(segnali.get(argomento), risorsaId)) {
            segnali.put(argomento, null);
        }
    }

    boolean vuota() {
        return !pronto && !battito && !sostituito && segnali.isEmpty();
    }

    /**
     * Toglie e restituisce gli eventi: prima {@code pronto}, poi i segnali, per ultimo {@code sostituito}; il battito
     * solo se non c'è altro, perché ogni evento dice già che il flusso è vivo.
     */
    List<Messaggio> estrai() {
        List<Messaggio> messaggi = new ArrayList<>(segnali.size() + 1);
        if (pronto) {
            messaggi.add(Messaggio.PRONTO);
        }
        segnali.forEach((argomento, risorsaId) -> messaggi.add(Messaggio.segnale(argomento, risorsaId)));
        if (sostituito) {
            messaggi.add(Messaggio.SOSTITUITO);
        }
        if (messaggi.isEmpty() && battito) {
            messaggi.add(Messaggio.BATTITO);
        }
        pronto = false;
        battito = false;
        sostituito = false;
        segnali.clear();
        return messaggi;
    }
}
