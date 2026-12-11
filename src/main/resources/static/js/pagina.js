import { collegaCampiTesto } from './campi-testo.js';
import { collegaControlliScelta } from './controlli-scelta.js';
import { annunciaErroreGestito } from './registro-errori.js';

/*
 * Un solo modello di avvio. Ogni pagina ha una sola entry, che importa i moduli senza effetti e chiama le loro funzioni
 * di avvio attraverso avviaSezioni: le dashboard direttamente (avvio-dashboard.js), per dare un nome a ogni sezione e
 * avvisare nel riquadro dell'esito; le altre pagine con avviaPagina. Fanno eccezione solo le entry dei frammenti della
 * testata (avvio-menu-account.js e avvio-centro-notifiche.js), che servono tutte le pagine dell'area riservata.
 */

/**
 * Avvia le sezioni insieme: una che non parte, anche per un errore immediato, non ferma le altre. Il guasto resta
 * nella console con il nome della sezione e, se c'è dove scriverlo, la pagina chiede di ricaricare. La causa è
 * annunciata alla pagina: se è un modulo di un rilascio precedente, ricarica-versione.js ricarica da solo.
 *
 * @param {Array<[string, () => *]>} lavori nome della sezione e funzione che la avvia
 * @param {Element | null} [esito] dove avvisare che una sezione non è partita
 * @returns {Promise<string[]>} i nomi delle sezioni che non sono partite
 */
export async function avviaSezioni(lavori, esito = null) {
    const esiti = await Promise.allSettled(lavori.map(([, avvia]) => new Promise(resolve => resolve(avvia()))));
    const falliti = [];
    esiti.forEach(({ status, reason }, i) => {
        if (status !== 'rejected') return;
        falliti.push(lavori[i][0]);
        console.error('Avvio non riuscito: ' + lavori[i][0], reason);
        annunciaErroreGestito(reason);
    });
    if (falliti.length && esito) esito.textContent = 'Una sezione della pagina non si è caricata. Ricarica la pagina.';
    return falliti;
}

/**
 * Avvio di una pagina fuori dalla dashboard: le sue parti, poi contatori e altezze dei campi di testo, menu a tendina e
 * calendari di PICUS, compresi quelli che le parti aggiungono.
 *
 * @param {...Function} avvii le funzioni che avviano le parti della pagina; il loro nome compare nella console
 * @returns {Promise<string[]>} i nomi delle parti che non sono partite
 */
export function avviaPagina(...avvii) {
    return avviaSezioni([...avvii, collegaCampiTesto, collegaControlliScelta].map(avvia => [avvia.name, avvia]));
}
