import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { leggiAOgniApertura, seguiImpostazioni } from './apertura-impostazioni.js';
import { confermaOperazione } from './conferma.js';
import { dalGiorno, formattaDataOra } from './formato-data.js';

const ENDPOINT = '/api/comunicazioni/misurazione-aperture';
const byId = id => document.getElementById(id);

/** Stato dell'interruttore come lo mostra la riga: da quando vale la scelta, se è stata cambiata. */
export function descriviMisurazione({ attiva, aggiornataIl }) {
    if (!aggiornataIl) return { testo: '', tono: '' };
    return {
        testo: `${attiva ? 'Attiva' : 'Spenta'} ${dalGiorno(formattaDataOra(aggiornataIl))}`, tono: attiva ? 'ok' : ''
    };
}

const confermaSpegnimento = () => confermaOperazione({
    titolo: 'Spegnere la misurazione delle aperture?',
    testo: 'Le email già spedite smettono subito di essere contate, anche se poi la riaccendi. I totali già '
        + 'calcolati restano.',
    azione: 'Spegni', pericolo: true
});

/**
 * Collega la riga «Misurazione delle aperture delle email» (#262) nella scheda «Privacy dei dati» delle impostazioni
 * del Banco: accendere subito, spegnere con conferma. Come le altre impostazioni si legge a ogni apertura, gestisce il
 * conflitto con un altro account del Banco e scarta i risultati di un'apertura precedente.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function initMisurazioneBanco({ segui = iscrivi } = {}) {
    const riga = byId('riga-misurazione');
    if (!riga) return undefined;
    const scheda = riga.closest('[role="tabpanel"]');
    const leva = byId('leva-misurazione');
    const stato = byId('stato-misurazione');
    const prova = byId('prova-misurazione');
    const riprova = byId('riprova-misurazione');
    const esito = byId('misurazione-esito');
    let impostazione = null;
    let inCorso = false;
    let turno = 0;
    const turnoAttuale = () => {
        const mio = turno;
        return () => mio === turno;
    };

    const mostra = letta => {
        impostazione = letta;
        const { testo, tono } = descriviMisurazione(letta);
        stato.textContent = testo;
        if (tono) stato.dataset.tono = tono;
        else delete stato.dataset.tono;
        prova.hidden = !letta.testiDiProva;
        leva.setAttribute('aria-checked', String(letta.attiva));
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
            esito.textContent = 'Un altro account del Banco ha cambiato la misurazione nel frattempo: ora vedi quella '
                + 'in vigore. Se serve, ripeti la scelta.';
        } catch (lettura) {
            if (attuale()) nonLetta('La misurazione è cambiata nel frattempo e non si è potuta rileggere. ' + lettura.message);
        }
    };

    const salva = async (attivare, attuale) => {
        occupa(true);
        esito.textContent = '';
        try {
            const salvata = await api(ENDPOINT, {
                method: 'PUT',
                sblocco: true,
                body: { attiva: attivare, versioneRecord: impostazione.versioneRecord }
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

    leva.addEventListener('click', async () => {
        if (inCorso || !impostazione) return;
        const attuale = turnoAttuale();
        const attivare = !impostazione.attiva;
        // Spegnere chiede conferma: le immagini delle email già spedite non contano più, anche dopo una riaccensione.
        if (!attivare && !await confermaSpegnimento()) return;
        if (attuale()) await salva(attivare, attuale);
    });
    riprova.addEventListener('click', () => void leggi());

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
    seguiImpostazioni(scheda, rileggi, segui);
    return leggiAOgniApertura(scheda, leggi);
}
