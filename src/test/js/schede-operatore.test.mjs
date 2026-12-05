import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto as FakeNode } from './supporto/dom-finto.mjs';
import {
    initSchedeOperatore,
    normalizzaDecimaleScheda,
    serializzaInvioScheda,
    valoreConteggioScheda
} from '../../main/resources/static/js/schede-operatore.js';


test('normalizzaDecimaleScheda valida i limiti di 13 cifre intere e 6 decimali senza perdere precisione', () => {
    assert.equal(normalizzaDecimaleScheda('1234567890123.123456', 'ore'), '1234567890123.123456');
    assert.equal(normalizzaDecimaleScheda('9999999999999.999999', 'costo'), '9999999999999.999999');
    assert.equal(normalizzaDecimaleScheda('12,50', 'ore'), '12.50');
    assert.equal(normalizzaDecimaleScheda('0', 'ore'), '0');
    assert.equal(normalizzaDecimaleScheda('0,00', 'ore'), '0.00');
    assert.equal(normalizzaDecimaleScheda('007.5', 'ore'), '7.5');

    for (const invalido of ['', '   ', '-1', '10000000000000', '1.1234567', '1e2', 'abc']) {
        assert.throws(() => normalizzaDecimaleScheda(invalido, 'ore'), Error);
    }
});

test('serializzaInvioScheda inserisce ore e costoOrarioLordo come numeri JSON esatti e serializza i testi normalmente', () => {
    const raw = serializzaInvioScheda({
        nome: 'Test "1234567890123.123456"',
        cognome: 'Rossi',
        luogoNascita: null,
        dataNascita: '1985-02-10',
        codiceFiscale: null,
        qualifica: null,
        tipologiaContratto: null,
        areaLivello: null,
        ore: '1234567890123.123456',
        costoOrarioLordo: '9999999999999.999999',
        conteggi: { minori: 4 }
    });
    assert.match(raw, /"ore":1234567890123\.123456,/);
    assert.match(raw, /"costoOrarioLordo":9999999999999\.999999,/);
    assert.match(raw, /"nome":"Test \\"1234567890123\.123456\\""/);
});

test('invio dal form schede-operatore trasmette nel corpo HTTP grezzo i decimali ad alta precisione non quotati', async t => {
    const form = new FakeNode('form', { id: 'scheda' });
    const campiInvio = new FakeNode('fieldset', { id: 'scheda-campi-invio' });
    const infoConfig = new FakeNode('p', { id: 'scheda-configurazione-info' });
    const esitoForm = new FakeNode('p', { id: 'scheda-esito' });
    const voci = new FakeNode('div', { id: 'voci-scheda' });
    const storico = new FakeNode('div', { id: 'schede-mie' });
    const esitoStorico = new FakeNode('p', { id: 'schede-mie-esito' });
    const btnAggiorna = new FakeNode('button', { id: 'schede-mie-aggiorna' });
    const submitBtn = new FakeNode('button'); submitBtn.type = 'submit';
    form._submit = submitBtn;

    const controlli = {
        anno: Object.assign(new FakeNode('input'), { value: '2026' }),
        trimestre: Object.assign(new FakeNode('select'), { value: '3' }),
        nome: Object.assign(new FakeNode('input'), { value: 'Ada "9999999999999.999999"' }),
        cognome: Object.assign(new FakeNode('input'), { value: 'Verdi' }),
        luogoNascita: Object.assign(new FakeNode('input'), { value: '' }),
        dataNascita: Object.assign(new FakeNode('input'), { value: '' }),
        codiceFiscale: Object.assign(new FakeNode('input'), { value: '' }),
        qualifica: Object.assign(new FakeNode('input'), { value: '' }),
        tipologiaContratto: Object.assign(new FakeNode('input'), { value: '' }),
        areaLivello: Object.assign(new FakeNode('input'), { value: '' }),
        ore: Object.assign(new FakeNode('input'), { value: '1234567890123.123456' }),
        costoOrarioLordo: Object.assign(new FakeNode('input'), { value: '9999999999999,999999' })
    };
    form.elements = controlli;

    const byId = new Map([
        ['scheda', form],
        ['scheda-campi-invio', campiInvio],
        ['scheda-configurazione-info', infoConfig],
        ['scheda-esito', esitoForm],
        ['voci-scheda', voci],
        ['schede-mie', storico],
        ['schede-mie-esito', esitoStorico],
        ['schede-mie-aggiorna', btnAggiorna]
    ]);
    const doc = {
        body: { dataset: {} },
        activeElement: null,
        getElementById: id => byId.get(id) ?? null,
        createElement: tag => new FakeNode(tag),
        createTextNode: text => Object.assign(new FakeNode('#text'), { textContent: String(text) })
    };
    const prevDoc = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: doc, configurable: true });
    t.after(() => {
        if (prevDoc) Object.defineProperty(globalThis, 'document', prevDoc);
        else delete globalThis.document;
    });

    let invioHttp = null;
    t.mock.method(globalThis, 'fetch', async (url, options = {}) => {
        if (url.startsWith('/api/monitoraggio/schede-operatore/modulo')) {
            return Response.json({
                trimestre: { anno: 2026, numero: 3 },
                versione: '0.1',
                campi: [{ nome: 'ore', obbligatorio: true }, { nome: 'costoOrarioLordo', obbligatorio: true }],
                configurazioneCategorie: {
                    codiceVersione: 'v1',
                    stato: 'PUBBLICATA',
                    categorie: [{ codice: 'minori', descrizione: 'Minori', definizione: 'Def', ordine: 0 }]
                }
            });
        }
        if (url === '/api/monitoraggio/schede-operatore/mie?pagina=0') {
            return Response.json({ elementi: [], pagina: 0, dimensione: 20, totale: 0, anni: [] });
        }
        if (url === '/api/auth/csrf') {
            return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-scheda' });
        }
        if (options.method === 'POST') {
            invioHttp = { url, options };
            return Response.json({ id: 'sch-1', trimestre: { anno: 2026, numero: 3 } }, { status: 201 });
        }
        throw new Error('URL imprevisto: ' + url);
    });

    await initSchedeOperatore();
    controlli.ore.value = '1234567890123.123456';
    controlli.costoOrarioLordo.value = '9999999999999,999999';
    voci.querySelectorAll('input[data-categoria]')[0].value = '2';

    await form.dispatch('submit', { preventDefault() {} });

    assert.ok(invioHttp, 'POST inviato');
    assert.equal(invioHttp.options.headers['Content-Type'], 'application/json');
    assert.equal(typeof invioHttp.options.body, 'string');
    assert.match(invioHttp.options.body, /"ore":1234567890123\.123456,/);
    assert.match(invioHttp.options.body, /"costoOrarioLordo":9999999999999\.999999,/);
    assert.match(invioHttp.options.body, /"nome":"Ada \\"9999999999999\.999999\\""/);
    assert.match(invioHttp.options.body, /"conteggi":\{"minori":2\}/);
});

test('valoreConteggioScheda e invio scheda preservano Long.MAX_VALUE come numero JSON non quotato', async t => {
    assert.equal(valoreConteggioScheda('9223372036854775807'), '9223372036854775807');
    assert.equal(valoreConteggioScheda('0'), 0);
    assert.throws(() => valoreConteggioScheda('9223372036854775808'));

    const form = new FakeNode('form', { id: 'scheda' });
    const campiInvio = new FakeNode('fieldset', { id: 'scheda-campi-invio' });
    const infoConfig = new FakeNode('p', { id: 'scheda-configurazione-info' });
    const esitoForm = new FakeNode('p', { id: 'scheda-esito' });
    const voci = new FakeNode('div', { id: 'voci-scheda' });
    const storico = new FakeNode('div', { id: 'schede-mie' });
    const esitoStorico = new FakeNode('p', { id: 'schede-mie-esito' });
    const btnAggiorna = new FakeNode('button', { id: 'schede-mie-aggiorna' });
    const submitBtn = new FakeNode('button'); submitBtn.type = 'submit';
    form._submit = submitBtn;
    form.append(submitBtn);

    const controlli = {
        anno: Object.assign(new FakeNode('input'), { value: '2026', disabled: false }),
        trimestre: Object.assign(new FakeNode('select'), { value: '3', disabled: false }),
        nome: Object.assign(new FakeNode('input'), { value: 'Mario', disabled: false }),
        cognome: Object.assign(new FakeNode('input'), { value: 'Rossi', disabled: false }),
        luogoNascita: Object.assign(new FakeNode('input'), { value: '' }),
        dataNascita: Object.assign(new FakeNode('input'), { value: '' }),
        codiceFiscale: Object.assign(new FakeNode('input'), { value: '' }),
        qualifica: Object.assign(new FakeNode('input'), { value: '' }),
        tipologiaContratto: Object.assign(new FakeNode('input'), { value: '' }),
        areaLivello: Object.assign(new FakeNode('input'), { value: '' }),
        ore: Object.assign(new FakeNode('input'), { value: '10', disabled: false }),
        costoOrarioLordo: Object.assign(new FakeNode('input'), { value: '20', disabled: false })
    };
    form.elements = controlli;

    const byId = new Map([
        ['scheda', form],
        ['scheda-campi-invio', campiInvio],
        ['scheda-configurazione-info', infoConfig],
        ['scheda-esito', esitoForm],
        ['voci-scheda', voci],
        ['schede-mie', storico],
        ['schede-mie-esito', esitoStorico],
        ['schede-mie-aggiorna', btnAggiorna]
    ]);
    const doc = {
        body: { dataset: {} },
        activeElement: null,
        getElementById: id => byId.get(id) ?? null,
        createElement: tag => new FakeNode(tag),
        createTextNode: text => Object.assign(new FakeNode('#text'), { textContent: String(text) })
    };
    const prevDoc = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: doc, configurable: true });
    t.after(() => {
        if (prevDoc) Object.defineProperty(globalThis, 'document', prevDoc);
        else delete globalThis.document;
    });

    let postPendente = null;
    let invioHttp = null;
    let rispondiErrore = true;
    t.mock.method(globalThis, 'fetch', async (url, options = {}) => {
        if (url.startsWith('/api/monitoraggio/schede-operatore/modulo')) {
            return Response.json({
                trimestre: { anno: 2026, numero: 3 },
                versione: '0.1',
                campi: [{ nome: 'ore', obbligatorio: true }, { nome: 'costoOrarioLordo', obbligatorio: true }],
                configurazioneCategorie: {
                    codiceVersione: 'v1',
                    stato: 'PUBBLICATA',
                    categorie: [{ codice: 'minori', descrizione: 'Minori', definizione: 'Def', ordine: 0 }]
                }
            });
        }
        if (url === '/api/monitoraggio/schede-operatore/mie?pagina=0') {
            return Response.json({ elementi: [], pagina: 0, dimensione: 20, totale: 0, anni: [] });
        }
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-scheda' });
        if (options.method === 'POST') {
            invioHttp = options;
            postPendente = Promise.withResolvers();
            const ok = await postPendente.promise;
            return ok
                ? Response.json({ id: 'sch-max', trimestre: { anno: 2026, numero: 3 } }, { status: 201 })
                : Response.json({ messaggio: 'Errore temporaneo' }, { status: 503 });
        }
        throw new Error('URL imprevisto: ' + url);
    });

    await initSchedeOperatore();
    const inputConteggio = voci.querySelectorAll('input[data-categoria]')[0];
    inputConteggio.value = '9223372036854775807';

    // Prima invio che fallisce: durante il POST tutti i controlli sono disabilitati, poi tornano modificabili coi dati intatti.
    const attesaErrore = form.dispatch('submit', { preventDefault() {} });
    for (let i = 0; i < 5 && !postPendente; i++) await new Promise(r => setImmediate(r));
    assert.equal(controlli.anno.disabled, true);
    assert.equal(controlli.trimestre.disabled, true);
    assert.equal(controlli.ore.disabled, true);
    assert.equal(controlli.costoOrarioLordo.disabled, true);
    assert.equal(inputConteggio.disabled, true);
    assert.equal(submitBtn.disabled, true);

    postPendente.resolve(false);
    await attesaErrore;
    assert.equal(controlli.anno.disabled, false);
    assert.equal(controlli.trimestre.disabled, false);
    assert.equal(controlli.ore.disabled, false);
    assert.equal(inputConteggio.disabled, false);
    assert.equal(inputConteggio.value, '9223372036854775807');

    // Secondo invio riuscito: Long.MAX_VALUE viaggia come numero JSON non quotato.
    postPendente = null;
    rispondiErrore = false;
    const attesaOk = form.dispatch('submit', { preventDefault() {} });
    for (let i = 0; i < 5 && !postPendente; i++) await new Promise(r => setImmediate(r));
    postPendente.resolve(true);
    await attesaOk;
    assert.match(invioHttp.body, /"conteggi":\{"minori":9223372036854775807\}/);
    assert.equal(rispondiErrore, false);
});
