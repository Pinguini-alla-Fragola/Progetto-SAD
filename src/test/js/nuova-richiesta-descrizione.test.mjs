/**
 * Descrizione della richiesta con l'oscuramento dei dati attivo e il servizio che lo esegue fermo: il modulo chiede al
 * server se la descrizione è compilabile, chiude il campo con un avviso e invia la richiesta senza descrizione.
 */
import test from 'node:test';
import assert from 'node:assert/strict';

const MODULO = '/api/richieste/modulo';
const SOSPESA = 'Descrizione non compilabile al momento per un disservizio. Puoi inviare la richiesta senza descrizione.';
const dati = { misuraId: 1, tipoDestinatario: 'PERSONA', comuneCodice: 'napoli', description: 'Esigenza sintetica' };
const originali = Object.fromEntries(['document', 'sessionStorage', 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));

function memoria() {
    const valori = new Map();
    return { getItem: k => valori.get(k) ?? null, setItem: (k, v) => valori.set(k, v), removeItem: k => valori.delete(k), valori };
}

/** Modulo con la verifica della descrizione dichiarata dal template; il server risponde con le funzioni date. */
async function pagina(t, { modulo, invio }) {
    const chiamate = [];
    const nodi = new Map();
    const nodo = id => {
        if (!nodi.has(id)) nodi.set(id, {
            hidden: true, disabled: false, textContent: '', dataset: {}, eventi: {},
            addEventListener(nome, azione) { this.eventi[nome] = azione; },
            querySelectorAll() { return []; }, querySelector() { return null; }, focus() {}
        });
        return nodi.get(id);
    };
    const form = nodo('richiestaForm');
    form.dataset = { utente: 'opt-a', csrfHeader: 'X-CSRF-TOKEN', csrfParametro: '_csrf', verificaDescrizione: MODULO };
    form.elements = Object.fromEntries(Object.entries(dati).map(([nome, value]) => [nome,
        { value, disabled: false, selectedOptions: [{ textContent: String(value) }], focus() {} }]));
    form.elements.namedItem = nome => nome === '_csrf' ? { value: 'csrf-opt-a' } : null;
    form.reset = () => Object.assign(form.elements.description, { value: '' });
    nodo('btnInvia').disabled = true;
    const fetch = async (url, opzioni = {}) => {
        const metodo = opzioni.method ?? 'GET';
        chiamate.push({ metodo, url, chiave: opzioni.headers?.['Idempotency-Key'], corpo: opzioni.body && JSON.parse(opzioni.body) });
        return url === MODULO ? modulo(chiamate) : invio(chiamate);
    };
    for (const [nome, value] of Object.entries({ document: { getElementById: nodo }, sessionStorage: memoria(), fetch })) {
        Object.defineProperty(globalThis, nome, { value, configurable: true, writable: true });
        t.after(() => originali[nome] ? Object.defineProperty(globalThis, nome, originali[nome]) : delete globalThis[nome]);
    }
    const { avviaNuovaRichiesta } = await import('../../main/resources/static/js/nuova-richiesta.js?test=' + crypto.randomUUID());
    avviaNuovaRichiesta();
    await quiete();
    return {
        chiamate, nodo, descrizione: form.elements.description, avviso: nodo('descrizione-sospesa'),
        invia: async () => { await form.eventi.submit({ preventDefault() {} }); await quiete(); },
        invii: () => chiamate.filter(({ metodo }) => metodo === 'POST')
    };
}

const quiete = async () => { for (let i = 0; i < 5; i++) await new Promise(setImmediate); };
const compilabile = valore => () => Response.json({ descrizioneCompilabile: valore });
const registrata = () => Response.json({ id: 'pratica' });

test('con il servizio di oscuramento fermo il campo si chiude con l’avviso e la richiesta parte senza descrizione', async t => {
    const ui = await pagina(t, { modulo: compilabile(false), invio: registrata });
    assert.deepEqual(ui.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', MODULO]]);
    assert.equal(ui.descrizione.disabled, true);
    assert.equal(ui.avviso.textContent, SOSPESA);

    await ui.invia();
    assert.equal(ui.invii().length, 1);
    assert.equal(ui.invii()[0].corpo.description, null, 'il testo rimasto nel campo chiuso non si invia');
    assert.equal(ui.nodo('conferma').hidden, false);
});

test('con la descrizione compilabile il campo resta aperto e la descrizione si invia', async t => {
    const ui = await pagina(t, { modulo: compilabile(true), invio: registrata });
    assert.equal(ui.descrizione.disabled, false);
    assert.equal(ui.avviso.textContent, '');

    await ui.invia();
    assert.equal(ui.invii()[0].corpo.description, dati.description);
});

test('se la verifica non risponde il campo resta aperto: decide il server all’invio', async t => {
    const ui = await pagina(t, {
        modulo: () => Response.json({ messaggio: 'Errore interno' }, { status: 500 }),
        invio: registrata
    });
    assert.equal(ui.descrizione.disabled, false);
    assert.equal(ui.avviso.textContent, '');

    await ui.invia();
    assert.equal(ui.invii()[0].corpo.description, dati.description);
});

test('se il servizio si ferma dopo l’apertura, il rifiuto dell’invio chiude il campo e il nuovo invio parte senza descrizione', async t => {
    const ui = await pagina(t, {
        modulo: chiamate => compilabile(chiamate.filter(({ url }) => url === MODULO).length === 1)(),
        invio: chiamate => chiamate.filter(({ metodo }) => metodo === 'POST').length === 1
            ? Response.json({ codice: 'RICHIESTA_NON_REGISTRATA', messaggio: 'Invio non disponibile, riprova' }, { status: 503 })
            : registrata()
    });
    assert.equal(ui.descrizione.disabled, false);

    await ui.invia();
    assert.equal(ui.nodo('errore-invio').textContent, 'Invio non disponibile, riprova');
    assert.equal(ui.chiamate.filter(({ url }) => url === MODULO).length, 2, 'dopo il rifiuto si verifica di nuovo il campo');
    assert.equal(ui.descrizione.disabled, true);
    assert.equal(ui.avviso.textContent, SOSPESA);
    assert.equal(ui.nodo('campi-invio').disabled, false, 'il modulo resta modificabile');

    await ui.invia();
    const [primo, secondo] = ui.invii();
    assert.equal(primo.corpo.description, dati.description);
    assert.equal(secondo.corpo.description, null);
    assert.notEqual(secondo.chiave, primo.chiave, 'la richiesta non registrata chiude la chiave: il nuovo invio ne usa una nuova');
    assert.equal(ui.nodo('conferma').hidden, false);
});

test('la verifica dell’apertura che risponde dopo quella del rifiuto non riapre il campo', async t => {
    let rispondiApertura;
    const ui = await pagina(t, {
        modulo: chiamate => chiamate.filter(({ url }) => url === MODULO).length === 1
            ? new Promise(risolvi => { rispondiApertura = () => risolvi(compilabile(true)()); })
            : compilabile(false)(),
        invio: chiamate => chiamate.filter(({ metodo }) => metodo === 'POST').length === 1
            ? Response.json({ codice: 'RICHIESTA_NON_REGISTRATA', messaggio: 'Invio non disponibile, riprova' }, { status: 503 })
            : registrata()
    });
    // La lettura sospesa si chiude comunque: lasciata in corso, api() la condividerebbe con i test successivi.
    t.after(() => rispondiApertura?.());
    assert.equal(ui.descrizione.disabled, false, 'la verifica dell’apertura è ancora in corso');

    await ui.invia();
    assert.equal(ui.chiamate.filter(({ url }) => url === MODULO).length, 2, 'il rifiuto non si unisce alla verifica in corso');
    assert.equal(ui.descrizione.disabled, true);

    rispondiApertura();
    await quiete();
    assert.equal(ui.descrizione.disabled, true, 'la risposta superata si scarta');
    assert.equal(ui.avviso.textContent, SOSPESA);

    await ui.invia();
    assert.equal(ui.invii()[1].corpo.description, null);
    assert.equal(ui.nodo('conferma').hidden, false);
});

test('un altro 503 conserva la chiave e non rifà la verifica del campo', async t => {
    const ui = await pagina(t, {
        modulo: compilabile(true),
        invio: chiamate => chiamate.filter(({ metodo }) => metodo === 'POST').length === 1
            ? Response.json({ codice: 'SERVICE_UNAVAILABLE', messaggio: 'Servizio non disponibile' }, { status: 503 })
            : registrata()
    });
    await ui.invia();
    assert.equal(ui.chiamate.filter(({ url }) => url === MODULO).length, 1);
    assert.equal(ui.descrizione.disabled, false);

    await ui.invia();
    const [primo, secondo] = ui.invii();
    assert.equal(secondo.chiave, primo.chiave, 'il nuovo tentativo verifica lo stesso invio');
    assert.equal(secondo.corpo.description, dati.description);
});
