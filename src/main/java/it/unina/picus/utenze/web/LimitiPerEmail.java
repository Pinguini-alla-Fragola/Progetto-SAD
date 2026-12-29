package it.unina.picus.utenze.web;

import java.util.Optional;

import it.unina.picus.utenze.web.LimitatoreRichieste.Ammissione;

/**
 * Tre limiti sulla stessa email digitata. Due contano le richieste di ciascuna origine: uno breve, che ferma le
 * raffiche, e uno giornaliero. Il terzo conta nelle 24 ore le richieste di tutte le origini e tiene basso il numero di
 * email che un anonimo può far arrivare a un indirizzo; è più alto del secondo, così chi esaurisce il proprio non
 * blocca il titolare che scrive da un'altra origine. Una richiesta passa solo se li supera tutti; se uno la rifiuta,
 * gli altri non la contano.
 *
 * @param breve limite su pochi minuti per email e origine
 * @param perOrigine limite sulle 24 ore per email e origine
 * @param totale limite sulle 24 ore per email, da qualsiasi origine
 */
record LimitiPerEmail(LimitatoreRichieste breve, LimitatoreRichieste perOrigine, LimitatoreRichieste totale) {

    /**
     * Posti riservati nei tre limiti.
     *
     * @param breve posto nel limite breve
     * @param perOrigine posto nel limite giornaliero dell'origine
     * @param totale posto nel limite giornaliero dell'email
     */
    record Ammissioni(Ammissione breve, Ammissione perOrigine, Ammissione totale) {}

    /**
     * Prova a riservare un posto in tutti i limiti.
     *
     * @param email email digitata, esista o no l'account
     * @param origine origine della richiesta ({@link it.unina.picus.shared.OrigineRichiesta})
     * @return i posti riservati, oppure vuoto se la richiesta supera uno dei limiti
     */
    Optional<Ammissioni> ammetti(String email, String origine) {
        String coppia = origine + '|' + email;
        Optional<Ammissione> nelBreve = breve.ammetti(coppia);
        if (nelBreve.isEmpty()) {
            return Optional.empty();
        }
        Optional<Ammissione> daOrigine = perOrigine.ammetti(coppia);
        if (daOrigine.isEmpty()) {
            breve.rilascia(nelBreve.get());
            return Optional.empty();
        }
        Optional<Ammissione> nelTotale = totale.ammetti(email);
        if (nelTotale.isEmpty()) {
            breve.rilascia(nelBreve.get());
            perOrigine.rilascia(daOrigine.get());
            return Optional.empty();
        }
        return Optional.of(new Ammissioni(nelBreve.get(), daOrigine.get(), nelTotale.get()));
    }

    /**
     * Restituisce i posti di una richiesta che non è stata presa in carico.
     *
     * @param ammissioni posti riservati da {@link #ammetti}
     */
    void rilascia(Ammissioni ammissioni) {
        breve.rilascia(ammissioni.breve());
        perOrigine.rilascia(ammissioni.perOrigine());
        totale.rilascia(ammissioni.totale());
    }
}
