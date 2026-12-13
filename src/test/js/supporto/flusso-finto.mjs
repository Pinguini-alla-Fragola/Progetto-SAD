/**
 * EventSource finto per il flusso degli aggiornamenti: il test sceglie quali eventi arrivano, con quali dati, e
 * quando il browser segnala un errore o chiude il flusso. Parte in connessione (readyState 0) come nel browser e
 * diventa aperto (1) al primo evento ricevuto.
 */
export class FlussoFinto extends EventTarget {
    readyState = 0;
    chiuso = false;

    /** @param {string} [percorso] indirizzo con cui la pagina ha aperto il flusso */
    constructor(percorso) {
        super();
        this.percorso = percorso;
    }

    close() {
        this.chiuso = true;
        this.readyState = 2;
    }

    /** Un evento del server, con i dati serializzati come li riceve la pagina. */
    invia(nome, dati = {}) {
        const evento = new Event(nome);
        evento.data = JSON.stringify(dati);
        this.readyState = 1;
        this.dispatchEvent(evento);
    }

    /** Un errore del flusso, con lo stato in cui il browser lo lascia (0 riconnessione, 2 chiuso). */
    errore(stato) {
        this.readyState = stato;
        this.dispatchEvent(new Event('error'));
    }
}
