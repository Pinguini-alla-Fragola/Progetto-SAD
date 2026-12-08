package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Optional;

import it.unina.picus.utenze.api.RuoloUtente;

/** Chi compila la scheda: l'operatore la invia completa, la OPT solo con i numeri dell'attività. */
public enum TipoScheda {
    /** Operatore del Banco: anagrafica, inquadramento, ore e attività. */
    OPERATORE,
    /** Organizzazione partner territoriale: solo l'attività, senza dati personali né pagamento. */
    OPT;

    /**
     * @param ruolo ruolo dell'account, anche assente
     * @return il tipo di scheda che il ruolo compila; vuoto per il Banco o per un ruolo assente
     */
    public static Optional<TipoScheda> di(RuoloUtente ruolo) {
        if (ruolo == RuoloUtente.OPERATORE) {
            return Optional.of(OPERATORE);
        }
        return ruolo == RuoloUtente.OPT ? Optional.of(OPT) : Optional.empty();
    }

    /** {@return il ruolo degli account che compilano questo tipo di scheda} */
    public RuoloUtente ruolo() {
        return this == OPERATORE ? RuoloUtente.OPERATORE : RuoloUtente.OPT;
    }
}
