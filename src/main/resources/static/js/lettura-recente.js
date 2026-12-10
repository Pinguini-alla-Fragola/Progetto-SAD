/**
 * Letture che si sostituiscono a vicenda: una vista che rilegge i suoi dati (un filtro cambiato, una ricerca digitata,
 * un segnale del server) mostra solo la risposta dell'ultima lettura partita. Una risposta arrivata in ritardo, di
 * successo o di errore, non prende il posto di quella più recente, e la lettura superata si annulla anche in rete.
 *
 * <p>Regola per chi la usa: dati da mostrare e focus si leggono dopo l'ultimo {@code await}, mai prima, perché
 * nell'attesa chi usa la pagina può aver cambiato filtro o riga.</p>
 */

/** {@return se l'errore è l'annullamento di una lettura superata, da non mostrare né registrare} */
export function annullata(causa) {
    return causa?.name === 'AbortError';
}

/**
 * Tiene la lettura più recente di una vista.
 *
 * <pre>{@code
 * const lettura = this.lettura.avvia();
 * const dati = await api(url, { signal: lettura.signal });
 * if (lettura.attuale()) mostra(dati);
 * }</pre>
 */
export class LetturaRecente {

    #controllo = null;
    #numero = 0;

    /**
     * Avvia una lettura e annulla quella in corso.
     *
     * @returns {{signal: AbortSignal, attuale: () => boolean}} {@code signal} da passare alle chiamate della lettura;
     *     {@code attuale()} dice, quando la risposta arriva, se nessuna lettura è partita dopo
     */
    avvia() {
        this.#controllo?.abort();
        const controllo = new AbortController();
        this.#controllo = controllo;
        const numero = ++this.#numero;
        return {
            signal: controllo.signal,
            attuale: () => numero === this.#numero
        };
    }

    /** {@return se una lettura è partita e non è ancora finita, né annullata} */
    get inCorso() {
        return Boolean(this.#controllo) && !this.#controllo.signal.aborted;
    }

    /** Annulla la lettura in corso senza avviarne un'altra: la sua risposta non sarà più attuale. */
    annulla() {
        this.#controllo?.abort();
        this.#controllo = null;
        this.#numero++;
    }

    /**
     * Segna come conclusa la lettura indicata, se è ancora l'ultima: da chiamare quando la sua risposta è stata
     * mostrata, così {@link LetturaRecente#inCorso} torna false.
     *
     * @param {{attuale: () => boolean}} lettura quella restituita da {@link LetturaRecente#avvia}
     */
    conclusa(lettura) {
        if (lettura.attuale()) this.#controllo = null;
    }
}
