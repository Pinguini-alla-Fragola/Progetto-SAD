/**
 * Pagina finta della comunicazione inviata (/comunicazioni/{id}) vista dal Banco, condivisa dai test delle conferme di
 * lettura e degli avvisi email: ha gli stessi agganci data-* del template comunicazioni/dettaglio.html, che
 * riscontri-comunicazione.test.mjs cerca nel template reale. Solo dati sintetici; fetch è simulato.
 */
import { NodoFinto, OpzioneFinta, OsservatoreFinto } from './dom-finto.mjs';
import { sostituisciGlobali } from './ambiente.mjs';

/** Gli agganci della parte del Banco che lo script collega. */
export const AGGANCI_BANCO = ['data-conferme', 'data-conferme-numero', 'data-conferme-testo', 'data-traccia',
    'data-avviso-email', 'data-destinatari', 'data-sollecito-zona', 'data-sollecito-barra', 'data-sollecito-testo',
    'data-sollecito', 'data-sollecito-azione', 'data-sollecito-esito'];
/** Agganci che nel template partono nascosti. */
const NASCOSTI = new Set(['data-avviso-email', 'data-sollecito-barra']);

function nodo(tag, aggancio, ...figli) {
    const elemento = new NodoFinto(tag);
    if (aggancio) {
        elemento.setAttribute(aggancio, '');
        elemento.hidden = NASCOSTI.has(aggancio);
    }
    elemento.append(...figli);
    return elemento;
}

/** Pagina del Banco con le parti che lo script collega, come nel template. */
function paginaBanco(id) {
    const barra = Object.assign(new NodoFinto('i'), { style: {} });
    const pagina = nodo('main', null,
        nodo('ul', null, nodo('li', 'data-avviso-email')),
        nodo('section', 'data-conferme',
            nodo('strong', 'data-conferme-numero'), nodo('span', 'data-conferme-testo'), nodo('div', 'data-traccia', barra)),
        nodo('section', 'data-destinatari', nodo('h2', null, 'Destinatari'),
            nodo('div', 'data-sollecito-zona',
                nodo('div', 'data-sollecito-barra', nodo('p', 'data-sollecito-testo'),
                    nodo('button', 'data-sollecito', nodo('span', 'data-sollecito-azione'))),
                nodo('p', 'data-sollecito-esito'))));
    pagina.id = 'contenuto';
    pagina.dataset.comunicazioneId = id;
    pagina.isConnected = true;
    const parte = aggancio => pagina.querySelector(`[${aggancio}]`);
    const destinatari = parte('data-destinatari');
    return {
        pagina, barra,
        numero: parte('data-conferme-numero'), testo: parte('data-conferme-testo'), conferme: parte('data-conferme'),
        traccia: parte('data-traccia'), avvisoEmail: parte('data-avviso-email'),
        barraSollecito: parte('data-sollecito-barra'), testoSollecito: parte('data-sollecito-testo'),
        sollecito: parte('data-sollecito'), azione: parte('data-sollecito-azione'),
        esitoSollecito: parte('data-sollecito-esito'),
        // Le parti dell'elenco le crea lo script dentro la sezione dei destinatari.
        get ricerca() { return destinatari.querySelector('input[type="search"]'); },
        get comune() { return destinatari.querySelector('select[data-filter="comune"]'); },
        get campoComune() { return destinatari.querySelector('input[role="combobox"]'); },
        get tipo() { return destinatari.querySelector('select[data-filter="tipo"]'); },
        get filtro() { return destinatari.querySelector('.list-pills'); },
        get azzera() { return destinatari.querySelector('.btn-quiet'); },
        get righe() { return destinatari.querySelector('.destinatari-righe'); },
        get esito() { return destinatari.querySelector('.picus-esito:not([data-sollecito-esito])'); },
        get pagine() { return destinatari.querySelector('.list-pagination'); },
        get testoPagine() { return this.pagine.children[0]; },
        get precedenti() { return this.pagine.children[1].children[0]; },
        get successivi() { return this.pagine.children[1].children[1]; },
        get sezioneEmail() { return parte('data-conferme').querySelector('.avvisi-email'); },
        destinatari
    };
}

/**
 * Prepara la pagina della comunicazione {@code id} con document, Option, MutationObserver e fetch per la durata del
 * test; ogni risposta è decisa da {@code rispondi(url, metodo)}, tranne il token CSRF. {@code globali} aggiunge altri
 * globali del browser. Le chiamate restano in {@code chiamate}; a fine test la pagina risulta lasciata, così i timer
 * di rilettura ancora in coda non aggiornano più nulla.
 *
 * Restituisce le parti senza spread: quelle dell'elenco sono getter, da leggere quando lo script le ha create.
 */
export function preparaPaginaComunicazione(t, id, rispondi, globali = {}) {
    const chiamate = [];
    const parti = paginaBanco(id);
    const corpo = new NodoFinto('body');
    corpo.append(parti.pagina);
    const documento = Object.assign(new EventTarget(), {
        activeElement: null,
        body: corpo,
        createElement: tag => new NodoFinto(tag),
        getElementById: idCercato => (idCercato === 'contenuto' ? parti.pagina : null),
        querySelector: selettore => corpo.querySelector(selettore),
        querySelectorAll: selettore => corpo.querySelectorAll(selettore)
    });
    sostituisciGlobali(t, {
        document: documento,
        Option: OpzioneFinta,
        MutationObserver: OsservatoreFinto,
        fetch: async (url, opzioni = {}) => {
            const metodo = opzioni.method ?? 'GET';
            chiamate.push({ url, metodo, headers: opzioni.headers ?? {}, corpo: opzioni.body ? JSON.parse(opzioni.body) : null });
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-sintetico' });
            return rispondi(url, metodo);
        },
        ...globali
    });
    t.after(() => { parti.pagina.isConnected = false; });
    return Object.assign(parti, { chiamate, documento });
}
