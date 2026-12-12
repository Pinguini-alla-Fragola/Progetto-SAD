import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { leggiAOgniApertura, seguiImpostazioni } from './apertura-impostazioni.js';
import { formattaDataOra } from './formato-data.js';

const ENDPOINT = '/api/comunicazioni/lettura';
const byId = id => document.getElementById(id);

/** {@return da quando vale la scelta, se è stata cambiata: la levetta dice già se la conferma è all'apertura} */
export function descriviLettura({ confermaAllApertura, aggiornataIl }) {
    if (!aggiornataIl) return '';
    return `${confermaAllApertura ? 'Accesa' : 'Spenta'} dal ${formattaDataOra(aggiornataIl)}`;
}

/**
 * Collega la scheda «Conferma di lettura» delle impostazioni del Banco: una levetta, accesa per confermare la lettura
 * all'apertura, spenta per il pulsante. Come la privacy dei dati: si salva dalla revisione letta, un 409 rilegge la
 * scelta in vigore, e una lettura o un salvataggio di un'apertura precedente non toccano quella nuova.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function initLetturaBanco({ segui = iscrivi } = {}) {
    const pannello = byId('impostazioni-lettura');
    if (!pannello) return undefined;
    const leva = byId('leva-lettura');
    const stato = byId('stato-lettura');
    const riprova = byId('riprova-lettura');
    const esito = byId('lettura-esito');
    let impostazione = null;
    let inCorso = false;
    let turno = 0;
    const turnoAttuale = () => {
        const mio = turno;
        return () => mio === turno;
    };

    const mostra = letta => {
        impostazione = letta;
        stato.textContent = descriviLettura(letta);
        leva.setAttribute('aria-checked', String(letta.confermaAllApertura));
        leva.hidden = false;
        riprova.hidden = true;
    };
    const nonLetta = messaggio => {
        impostazione = null;
        stato.textContent = '';
        esito.textContent = messaggio;
        leva.hidden = true;
        riprova.hidden = false;
    };
    const occupa = attivo => {
        inCorso = attivo;
        leva.disabled = attivo || !impostazione;
        if (attivo) leva.setAttribute('aria-busy', 'true');
        else leva.removeAttribute('aria-busy');
    };

    const leggi = async () => {
        turno += 1;
        const attuale = turnoAttuale();
        occupa(true);
        esito.textContent = '';
        riprova.hidden = true;
        try {
            const letta = await api(ENDPOINT, { condividi: false, sblocco: true });
            if (attuale()) mostra(letta);
        } catch (errore) {
            if (attuale()) nonLetta(errore.message);
        } finally {
            if (attuale()) occupa(false);
        }
    };

    const rileggiDopoConflitto = async attuale => {
        try {
            const letta = await api(ENDPOINT, { condividi: false, sblocco: true });
            if (!attuale()) return;
            mostra(letta);
            esito.textContent = 'Un altro account del Banco ha cambiato l’impostazione nel frattempo: ora vedi quella '
                + 'in vigore. Se serve, ripeti la scelta.';
        } catch (lettura) {
            if (attuale()) nonLetta('L’impostazione è cambiata nel frattempo e non si è potuta rileggere. ' + lettura.message);
        }
    };

    const salva = async (allApertura, attuale) => {
        occupa(true);
        esito.textContent = '';
        try {
            const salvata = await api(ENDPOINT, {
                method: 'PUT',
                sblocco: true,
                body: { confermaAllApertura: allApertura, versioneRecord: impostazione.versioneRecord }
            });
            if (attuale()) mostra(salvata);
        } catch (errore) {
            if (!attuale()) return;
            if (errore.stato === 409) await rileggiDopoConflitto(attuale);
            else esito.textContent = errore.message;
        } finally {
            if (attuale()) occupa(false);
        }
    };

    leva.addEventListener('click', () => {
        if (inCorso || !impostazione) return;
        void salva(!impostazione.confermaAllApertura, turnoAttuale());
    });
    riprova.addEventListener('click', () => void leggi());

    // Un altro account del Banco ha cambiato l'impostazione: si rilegge senza interrompere una scelta in corso.
    const rileggi = async ({ automatica } = {}) => {
        if (inCorso || !impostazione) return;
        const attuale = turnoAttuale();
        try {
            const letta = await api(ENDPOINT, { condividi: false, sblocco: true, automatica });
            if (attuale() && !inCorso) mostra(letta);
        } catch {
            // Resta lo stato di prima: la prossima apertura lo rilegge.
        }
    };
    seguiImpostazioni(pannello, rileggi, segui);
    return leggiAOgniApertura(pannello, leggi);
}
