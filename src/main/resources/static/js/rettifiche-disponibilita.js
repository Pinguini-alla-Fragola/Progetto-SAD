import { formattaDataOra } from './formato-data.js';

/**
 * Finestra di rettifica come la restituisce il server ({@code stato}, {@code scadenza}, {@code aperta}) in parole per
 * chi ha inviato i dati, con il tono del riquadro. Lo stato lo decide il server, con le stesse regole del salvataggio:
 * la pagina non lo ricalcola con l'orologio del dispositivo.
 *
 * @param {{stato?: string, scadenza?: string|null}} finestra stato della finestra
 * @param {{oggetto: string, chiusa: string}} testi che cosa si corregge e il testo per la finestra chiusa
 * @returns {{stato: 'aperte'|'chiuse'|'scadute', testo: string}}
 */
export function descriviDisponibilita({ stato, scadenza } = {}, { oggetto, chiusa }) {
    if (stato === 'APERTA') {
        return {
            stato: 'aperte',
            testo: scadenza
                ? `Puoi correggere ${oggetto} fino al ${formattaDataOra(scadenza)} (ora di Roma).`
                : `Puoi correggere ${oggetto}: il Banco non ha fissato una scadenza.`
        };
    }
    if (stato === 'SCADUTA') {
        return {
            stato: 'scadute',
            testo: `Il termine per correggere ${oggetto} è scaduto il ${formattaDataOra(scadenza)} (ora di Roma).`
        };
    }
    return { stato: 'chiuse', testo: chiusa };
}

/**
 * Riquadro «Correggi invio» con stato, testo e pulsante. Ogni aggiornamento ha un progressivo: la risposta di una
 * verifica superata non sovrascrive quella più recente.
 */
export class RiquadroRettifica {
    /**
     * @param {{riquadro: HTMLElement, testo: HTMLElement, pulsante: HTMLButtonElement}} nodi elementi del riquadro
     * @param {{oggetto: string, chiusa: string}} testi testi della finestra
     */
    constructor({ riquadro, testo, pulsante }, testi) {
        Object.assign(this, { riquadro, testo, pulsante, testi });
        this.progressivo = 0;
    }

    /** Nasconde il riquadro e scarta le verifiche in corso. */
    nascondi() {
        this.progressivo++;
        this.riquadro.hidden = true;
    }

    /** Mostra un testo senza consentire la correzione, per esempio mentre si verifica o se serve un altro filtro. */
    blocca(testo) {
        this.riquadro.hidden = false;
        this.riquadro.dataset.stato = '';
        this.testo.textContent = testo;
        this.pulsante.disabled = true;
    }

    /**
     * Chiede al server se la correzione è ammessa e aggiorna il riquadro.
     *
     * @param {() => Promise<{finestra: object, ammessa: boolean}>} leggi lettura della disponibilità
     * @returns {Promise<boolean>} se la correzione è ammessa; {@code false} anche per una verifica superata
     */
    async verifica(leggi) {
        const richiesta = ++this.progressivo;
        this.blocca('Verifica delle correzioni in corso…');
        try {
            const { finestra, ammessa } = await leggi();
            if (richiesta !== this.progressivo) return false;
            const descrizione = descriviDisponibilita(finestra, this.testi);
            this.riquadro.dataset.stato = descrizione.stato;
            this.testo.textContent = descrizione.testo;
            this.pulsante.disabled = !ammessa;
            return Boolean(ammessa);
        } catch (errore) {
            if (richiesta !== this.progressivo) return false;
            this.testo.textContent = errore?.message || 'Impossibile verificare se le correzioni sono aperte.';
            return false;
        }
    }
}
