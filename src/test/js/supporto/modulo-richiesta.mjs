/**
 * Pagina «Nuova richiesta» finta, condivisa dai test di nuova-richiesta.js: il modulo compilato con i dati di prova,
 * gli elementi cercati per id, la memoria della scheda e il server finto dato dal test.
 */
import { sostituisciGlobali } from './ambiente.mjs';
import { NodoFinto } from './dom-finto.mjs';

/** Valori del modulo compilato. */
export const DATI_RICHIESTA = Object.freeze({
    misuraId: 1, tipoDestinatario: 'PERSONA', comuneCodice: 'napoli', description: 'Esigenza sintetica'
});

/** Risposta del server alla richiesta del token CSRF. */
export const rispostaCsrf = () => Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });

/** sessionStorage in memoria; {@code valori} lascia al test il contenuto. */
export function memoria() {
    const valori = new Map();
    return { getItem: k => valori.get(k) ?? null, setItem: (k, v) => valori.set(k, v), removeItem: k => valori.delete(k), valori };
}

/** Campo del modulo con il valore dato; i select espongono anche l'opzione scelta. */
function campo(valore) {
    return Object.assign(new NodoFinto('input'), { value: valore, selectedOptions: [{ textContent: String(valore) }] });
}

/**
 * Prepara la pagina e avvia nuova-richiesta.js da un'importazione nuova, come dopo un caricamento della pagina.
 * Gli elementi cercati per id partono nascosti, come nel template.
 *
 * @param {import('node:test').TestContext} t contesto del test
 * @param {object} opzioni
 * @param {object} opzioni.storage sessionStorage della scheda
 * @param {Function} opzioni.fetch server finto
 * @param {string} [opzioni.utente] account OPT indicato dal modulo
 * @param {string} [opzioni.token] token CSRF scritto nel modulo
 * @param {object} [opzioni.dataset] altri data- del modulo
 * @param {object} [opzioni.altriCampi] campi del modulo raggiungibili solo con elements.namedItem
 * @param {string[]} [opzioni.assenti] id che la pagina non contiene
 * @param {object} [opzioni.globali] altri globali del browser
 */
export async function apriNuovaRichiesta(t, {
    storage, fetch, utente = 'opt-a', token = 'csrf-' + utente, dataset = {}, altriCampi = {}, assenti = [], globali = {}
}) {
    const nodi = new Map();
    const nodo = id => {
        if (!nodi.has(id)) nodi.set(id, Object.assign(new NodoFinto('div', { id }), { hidden: true }));
        return nodi.get(id);
    };
    const form = nodo('richiestaForm');
    Object.assign(form.dataset, { utente, csrfHeader: 'X-CSRF-TOKEN', csrfParametro: '_csrf' }, dataset);
    form.elements = Object.fromEntries(Object.entries(DATI_RICHIESTA).map(([nome, valore]) => [nome, campo(valore)]));
    const nominati = { _csrf: { value: token }, ...altriCampi };
    form.elements.namedItem = nome => nominati[nome] ?? null;
    form.reset = () => { form.elements.description.value = ''; };
    nodo('btnInvia').disabled = true;
    const getElementById = id => assenti.includes(id) ? null : nodo(id);
    sostituisciGlobali(t, { document: { getElementById, createElement: tag => new NodoFinto(tag) }, sessionStorage: storage, fetch, ...globali });
    const { avviaNuovaRichiesta } = await import('../../../main/resources/static/js/nuova-richiesta.js?test=' + crypto.randomUUID());
    avviaNuovaRichiesta();
    return {
        nodo,
        form,
        invia: () => form.dispatch('submit'),
        nuovo: () => nodo('nuovo-invio').dispatchEvent({ type: 'click' })
    };
}
