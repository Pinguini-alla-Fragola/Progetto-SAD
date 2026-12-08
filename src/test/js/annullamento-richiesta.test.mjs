import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto as FakeNode } from './supporto/dom-finto.mjs';

const TEMPLATE_DETTAGLIO = new URL('../../main/resources/templates/richieste/dettaglio.html', import.meta.url);
const TEMPLATE_PARTI_DETTAGLIO = new URL('../../main/resources/templates/richieste/dettaglio-parti.html', import.meta.url);
const MOTIVO_SEGRETO = 'Motivo riservato di verifica 123';


test('il dialog di annullamento usa method=post e controlli disabilitati prima del JS', () => {
    // Il dialog è definito una volta nelle parti condivise e incluso una volta dalla pagina di chi coordina o eroga.
    // La pagina della OPT titolare lo include a sua volta: vedi dettaglio-titolare.test.mjs.
    const html = readFileSync(TEMPLATE_PARTI_DETTAGLIO, 'utf8');
    const inclusioni = testo => testo.match(/dettaglio-parti :: annullamento\}/g)?.length ?? 0;
    assert.equal(inclusioni(readFileSync(TEMPLATE_DETTAGLIO, 'utf8')), 1);
    assert.equal(inclusioni(html), 0, 'le parti condivise definiscono il dialog senza includerlo');
    assert.equal(html.match(/th:fragment="annullamento"/g)?.length, 1);
    const dialogo = html.match(/<dialog th:fragment="annullamento"[\s\S]*?<\/dialog>/)?.[0];
    assert.ok(dialogo, 'dialog #dialogo-annullamento presente in dettaglio-parti.html');
    assert.match(dialogo, /id="dialogo-annullamento"/);
    assert.match(dialogo, /aria-labelledby="titolo-annullamento"/);
    assert.match(dialogo, /<h2 id="titolo-annullamento">Annullare la richiesta\?<\/h2>/);
    assert.match(dialogo, /<button id="annullamento-indietro" type="button"[^>]*>Indietro<\/button>/);
    const sezione = dialogo.match(/<form id="form-annullamento"[\s\S]*?<\/form>/)?.[0];
    assert.ok(sezione, 'form #form-annullamento presente in dettaglio-parti.html');
    assert.match(sezione, /<form id="form-annullamento"[^>]*method="post"/);
    assert.match(sezione, /<fieldset id="campi-annullamento"[^>]*\bdisabled\b/);
    assert.match(sezione, /<textarea id="annullamento-motivo"[^>]*\bdisabled\b/);
    assert.match(sezione, /<button id="annulla-richiesta"[^>]*type="submit"[^>]*\bdisabled\b/);
});

async function setupAnnullamento(t, { motivoObbligatorio = 'true', fetchHandler }) {
    const nodi = new Map([
        ['contenuto', new FakeNode('main', { id: 'contenuto' })],
        ['menu-annulla', new FakeNode('button', { id: 'menu-annulla' })],
        ['dialogo-annullamento', new FakeNode('dialog', { id: 'dialogo-annullamento' })],
        ['annullamento-indietro', new FakeNode('button', { id: 'annullamento-indietro' })],
        ['form-annullamento', new FakeNode('form', { id: 'form-annullamento' })],
        ['campi-annullamento', new FakeNode('fieldset', { id: 'campi-annullamento' })],
        ['annullamento-motivo', new FakeNode('textarea', { id: 'annullamento-motivo' })],
        ['errore-annullamento-motivo', new FakeNode('p', { id: 'errore-annullamento-motivo' })],
        ['annulla-richiesta', new FakeNode('button', { id: 'annulla-richiesta' })],
        ['annullamento-rileggi', new FakeNode('a', { id: 'annullamento-rileggi' })],
        ['esito-annullamento', new FakeNode('p', { id: 'esito-annullamento' })]
    ]);
    const contenuto = nodi.get('contenuto');
    contenuto.dataset = { richiestaId: 'req-123', misura: 'M01 · Accoglienza', opt: 'OPT Alfa' };
    const form = nodi.get('form-annullamento');
    form.dataset = { motivoObbligatorio };
    const campi = nodi.get('campi-annullamento');
    const textarea = nodi.get('annullamento-motivo');
    const submitBtn = nodi.get('annulla-richiesta');
    const rileggi = nodi.get('annullamento-rileggi');
    campi.disabled = true;
    textarea.disabled = true;
    submitBtn.disabled = true;
    rileggi.hidden = true;

    const body = new FakeNode('body');
    let reloaded = false;
    const doc = {
        body,
        activeElement: null,
        addEventListener() {},
        querySelectorAll: () => [],
        getElementById: id => (id === 'contenuto' ? null : (nodi.get(id) ?? null)),
        createElement: tag => new FakeNode(tag),
        createTextNode: text => {
            const n = new FakeNode('#text');
            n.textContent = String(text);
            return n;
        }
    };
    const prevDoc = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const prevLoc = Object.getOwnPropertyDescriptor(globalThis, 'location');
    Object.defineProperty(globalThis, 'document', { value: doc, configurable: true });
    Object.defineProperty(globalThis, 'location', {
        value: { reload() { reloaded = true; } },
        configurable: true
    });
    t.after(() => {
        if (prevDoc) Object.defineProperty(globalThis, 'document', prevDoc);
        else delete globalThis.document;
        if (prevLoc) Object.defineProperty(globalThis, 'location', prevLoc);
        else delete globalThis.location;
    });
    t.mock.method(globalThis, 'fetch', fetchHandler);

    const { avviaAnnullamentoRichiesta } = await import(
        '../../main/resources/static/js/dettaglio-richiesta.js?test=' + Math.random()
    );
    doc.getElementById = id => nodi.get(id) ?? null;
    assert.equal(campi.disabled, true);
    avviaAnnullamentoRichiesta(contenuto);
    assert.equal(campi.disabled, false);
    assert.equal(textarea.disabled, false);
    assert.equal(submitBtn.disabled, false);

    return {
        form,
        campi,
        textarea,
        submitBtn,
        rileggi,
        esito: nodi.get('esito-annullamento'),
        erroreMotivo: nodi.get('errore-annullamento-motivo'),
        dialogo: nodi.get('dialogo-annullamento'),
        wasReloaded: () => reloaded,
        apri: () => nodi.get('menu-annulla').dispatch('click'),
        indietro: () => nodi.get('annullamento-indietro').dispatch('click')
    };
}

test('«Indietro» non invia richieste e conserva il motivo; l\'invio dal dialog manda il POST solo con il corpo JSON', async t => {
    const chiamate = [];
    const ui = await setupAnnullamento(t, {
        fetchHandler: async (url, options = {}) => {
            chiamate.push({ url, options });
            if (url === '/api/auth/csrf') {
                return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-annulla' });
            }
            return Response.json({ id: 'req-123', stato: 'ANNULLATA' });
        }
    });
    ui.dialogo.close = () => { ui.dialogo.open = false; };

    await ui.apri();
    assert.equal(ui.dialogo.open, true);
    ui.textarea.value = MOTIVO_SEGRETO;
    await ui.indietro();
    assert.equal(ui.dialogo.open, false);
    assert.equal(chiamate.length, 0);
    assert.equal(ui.textarea.value, MOTIVO_SEGRETO);

    await ui.apri();
    let prevented = false;
    await ui.form.dispatch('submit', { preventDefault() { prevented = true; } });

    assert.equal(prevented, true, 'il form non parte mai senza JS: il motivo non finisce nell\'URL');
    assert.equal(ui.wasReloaded(), true);
    assert.equal(chiamate.length, 2);
    assert.equal(chiamate[1].url, '/api/richieste/req-123/annullamento');
    assert.equal(chiamate[1].url.includes('motivo'), false);
    assert.equal(chiamate[1].options.method, 'POST');
    assert.deepEqual(JSON.parse(chiamate[1].options.body), { motivo: MOTIVO_SEGRETO });
});

test('un errore del server mantiene il motivo nel form e rende visibile il collegamento per rileggere lo stato', async t => {
    const ui = await setupAnnullamento(t, {
        fetchHandler: async url => {
            if (url === '/api/auth/csrf') {
                return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-annulla' });
            }
            return Response.json({ codice: 'CONFLICT', messaggio: 'Stato aggiornato nel frattempo' }, { status: 409 });
        }
    });

    await ui.apri();
    ui.textarea.value = MOTIVO_SEGRETO;
    await ui.form.dispatch('submit', { preventDefault() {} });

    assert.equal(ui.wasReloaded(), false);
    assert.equal(ui.textarea.value, MOTIVO_SEGRETO);
    assert.equal(ui.rileggi.hidden, false);
    assert.equal(ui.campi.disabled, false);
    assert.equal(ui.textarea.disabled, false);
    assert.equal(ui.submitBtn.disabled, false);
});
