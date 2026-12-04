/**
 * Avvio della dashboard del Banco: la prima apertura della Rendicontazione consulta da sola schede e conteggi del periodo
 * proposto. Ognuno dei due moduli si invia quando la sua sezione è partita, senza aspettare le altre sezioni: qui le
 * letture delle altre sezioni (richieste, catalogo, offerte, avvisi...) restano in sospeso per tutto il test.
 *
 * I moduli girano su un DOM minimo; i due moduli di consultazione registrano le richieste di invio e se in quel momento
 * avevano già il gestore di invio.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import { dimenticaElenchi } from '../../main/resources/static/js/catalogo-condiviso.js';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';

/** Modulo che registra le richieste di invio, come requestSubmit del browser, senza navigare. */
class ModuloFinto extends NodoFinto {
    inviiRichiesti = [];
    elements = { anno: { value: '' }, trimestre: { value: '' }, annoFine: { value: '' }, trimestreFine: { value: '' } };
    requestSubmit() { this.inviiRichiesti.push({ conGestore: (this.eventi.submit ?? []).length > 0 }); }
}

/**
 * Cornice della dashboard, una prima sezione con l'elenco degli avvisi di annullamento (la cui lettura resta in sospeso),
 * la sezione Rendicontazione e i due moduli di consultazione con i loro riquadri.
 */
function costruisciDashboard() {
    const body = new NodoFinto('body');
    body.dataset = { area: 'banco', utente: 'banco-1' };
    const menu = new NodoFinto('nav', { classe: 'area-nav' });
    for (const hash of ['#panoramica', '#rendicontazione']) menu.append(Object.assign(new NodoFinto('a'), { hash }));
    const panoramica = new NodoFinto('section', { id: 'panoramica' });
    panoramica.append(new NodoFinto('div', { id: 'avvisi-annullamento', classe: 'picus-list' }));
    const sezione = new NodoFinto('section', { id: 'rendicontazione' });
    const moduli = {};
    for (const id of ['riepilogo-schede', 'riepilogo-opt']) {
        moduli[id] = new ModuloFinto('form', { id });
        sezione.append(moduli[id]);
        for (const parte of ['lista', 'totali', 'esito', 'riprova', 'avvertenza']) {
            sezione.append(new NodoFinto(parte === 'riprova' ? 'button' : 'div', { id: `${id}-${parte}` }));
        }
    }
    body.append(
        new NodoFinto('button', { id: 'logout' }),
        new NodoFinto('p', { id: 'area-esito' }),
        new NodoFinto('a', { classe: 'skip-link' }),
        new NodoFinto('main', { id: 'contenuto' }),
        menu,
        panoramica,
        sezione
    );
    return { body, sezione, moduli };
}

/** Documento con eventi veri, window e history minimi; il promemoria periodico non parte davvero. */
function installaAmbiente(t, body, fetch, hash) {
    const doc = Object.assign(new EventTarget(), {
        body,
        activeElement: null,
        getElementById: id => body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    });
    const valori = {
        document: doc,
        window: { addEventListener() {}, matchMedia: () => ({ matches: false, addEventListener() {} }), scrollTo() {} },
        location: { hash },
        history: { pushState() {} }
    };
    const precedenti = Object.keys(valori).map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]);
    for (const [nome, valore] of Object.entries(valori)) {
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
    }
    t.after(() => {
        for (const [nome, descrittore] of precedenti) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    t.mock.timers.enable({ apis: ['setInterval'] });
    t.mock.method(globalThis, 'fetch', fetch);
    t.mock.method(console, 'warn', () => {});
    dimenticaElenchi();
    dimenticaTokenCsrf();
    return doc;
}

const attendiCoda = async (giri = 20) => {
    for (let i = 0; i < giri; i++) await new Promise(resolve => setImmediate(resolve));
};

/**
 * Avvia la dashboard del Banco. Il catalogo delle misure, che serve ai conteggi, risponde solo quando il test lo
 * libera; ogni altra lettura resta in sospeso.
 */
async function avviaBanco(t, { hash = '' } = {}) {
    const { body, sezione, moduli } = costruisciDashboard();
    let liberaCatalogo;
    const catalogo = new Promise(resolve => { liberaCatalogo = () => resolve(Response.json([])); });
    const letture = [];
    installaAmbiente(t, body, async url => {
        letture.push(String(url));
        return String(url).startsWith('/api/catalogo/misure/tutte') ? catalogo : new Promise(() => {});
    }, hash);
    const errori = t.mock.method(console, 'error', () => {});
    const { avviaDashboard } = await import('../../main/resources/static/js/avvio-dashboard.js');
    const avvio = avviaDashboard();
    await attendiCoda();
    return {
        sezione, moduli, letture, avvio, liberaCatalogo,
        sezioniNonPartite: () => errori.mock.calls.map(({ arguments: [testo] }) => String(testo))
            .filter(testo => testo.startsWith('Avvio non riuscito: ')),
        apriRendicontazione: () => pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: sezione })
    };
}

test('con un’altra sezione ancora in attesa, aprire la Rendicontazione consulta schede e conteggi appena pronti', async t => {
    const ui = await avviaBanco(t);
    let avvioConcluso = false;
    void ui.avvio.then(() => { avvioConcluso = true; });
    assert.ok(ui.letture.some(url => !url.startsWith('/api/catalogo/')), 'un’altra sezione aspetta una risposta che non arriva');

    ui.apriRendicontazione();
    await attendiCoda();
    assert.deepEqual(ui.moduli['riepilogo-schede'].inviiRichiesti, [{ conGestore: true }],
        'le schede partono subito: la loro sezione non aspetta letture');
    assert.deepEqual(ui.moduli['riepilogo-opt'].inviiRichiesti, [],
        'i conteggi aspettano il catalogo delle misure, che serve alla loro consultazione');

    ui.liberaCatalogo();
    await attendiCoda();
    assert.deepEqual(ui.moduli['riepilogo-opt'].inviiRichiesti, [{ conGestore: true }]);
    assert.equal(avvioConcluso, false, 'le altre sezioni sono ancora in attesa delle loro risposte');
    assert.deepEqual(ui.sezioniNonPartite().filter(testo => /conteggi|schede ricevute/.test(testo)), []);
});

test('la consultazione automatica parte solo alla prima apertura della Rendicontazione', async t => {
    const ui = await avviaBanco(t);
    ui.liberaCatalogo();
    await attendiCoda();
    assert.deepEqual(ui.moduli['riepilogo-schede'].inviiRichiesti, [], 'prima dell’apertura non si consulta nulla');

    ui.apriRendicontazione();
    await attendiCoda();
    ui.apriRendicontazione();
    await attendiCoda();

    assert.equal(ui.moduli['riepilogo-schede'].inviiRichiesti.length, 1);
    assert.equal(ui.moduli['riepilogo-opt'].inviiRichiesti.length, 1);
});

test('aprendo la dashboard direttamente sulla Rendicontazione, i due moduli si consultano appena pronti', async t => {
    const ui = await avviaBanco(t, { hash: '#rendicontazione' });
    assert.deepEqual(ui.moduli['riepilogo-schede'].inviiRichiesti, [{ conGestore: true }]);
    assert.deepEqual(ui.moduli['riepilogo-opt'].inviiRichiesti, []);

    ui.liberaCatalogo();
    await attendiCoda();

    assert.deepEqual(ui.moduli['riepilogo-opt'].inviiRichiesti, [{ conGestore: true }]);
});
