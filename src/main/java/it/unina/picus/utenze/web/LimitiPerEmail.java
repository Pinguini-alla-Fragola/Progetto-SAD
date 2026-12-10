package it.unina.picus.utenze.web;

import java.util.Optional;

import it.unina.picus.utenze.web.LimitatoreRichieste.Ammissione;

/**
 * Due limiti sulla stessa email digitata: uno breve, che ferma le raffiche, e uno giornaliero, che tiene basso il
 * numero di email che un anonimo può far arrivare a un indirizzo in un giorno. Una richiesta passa solo se li supera
 * entrambi; se uno la rifiuta, l'altro non la conta.
 *
 * @param breve limite su pochi minuti
 * @param giornaliero limite sulle 24 ore
 */
record LimitiPerEmail(LimitatoreRichieste breve, LimitatoreRichieste giornaliero) {

    /**
     * Posti riservati nei due limiti.
     *
     * @param breve posto nel limite breve
     * @param giornaliero posto nel limite giornaliero
     */
    record Ammissioni(Ammissione breve, Ammissione giornaliero) {}

    /**
     * Prova a riservare un posto in entrambi i limiti.
     *
     * @param email email digitata, esista o no l'account
     * @return i posti riservati, oppure vuoto se la richiesta supera uno dei due limiti
     */
    Optional<Ammissioni> ammetti(String email) {
        Optional<Ammissione> nelBreve = breve.ammetti(email);
        if (nelBreve.isEmpty()) {
            return Optional.empty();
        }
        Optional<Ammissione> nelGiorno = giornaliero.ammetti(email);
        if (nelGiorno.isEmpty()) {
            breve.rilascia(nelBreve.get());
            return Optional.empty();
        }
        return Optional.of(new Ammissioni(nelBreve.get(), nelGiorno.get()));
    }

    /**
     * Restituisce i posti di una richiesta che non è stata presa in carico.
     *
     * @param ammissioni posti riservati da {@link #ammetti}
     */
    void rilascia(Ammissioni ammissioni) {
        breve.rilascia(ammissioni.breve());
        giornaliero.rilascia(ammissioni.giornaliero());
    }
}
