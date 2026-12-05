import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto as FakeNode } from './supporto/dom-finto.mjs';

/** Pagina di un elenco come la restituisce il server, con tutte le voci del caso. */
const paginaDi = (elementi, operatori = {}) => ({ elementi, pagina: 0, dimensione: 20, totale: elementi.length, operatori });
/** Nominativi come li restituisce il server con la pagina delle schede ricevute. */
const MARIO_INTERNO = { nome: 'Mario Rossi', riferimento: 'INTERNO_BANCO', stato: 'ATTIVO', omonimo: true };
const MARIO_ESTERNO = { nome: 'Mario Rossi', riferimento: 'ESTERNO_PAGATO_BANCO', stato: 'REVOCATO', omonimo: true };

/** Attende che le letture avviate senza attesa (la pagina delle schede) abbiano finito. */
async function attendiCoda(giri = 10) {
    for (let i = 0; i < giri; i++) await new Promise(resolve => setImmediate(resolve));
}

async function setupDom(t, fetchHandler, extraOps = []) {
    const byId = new Map();
    const getOrCreate = (id, tag = 'div') => {
        if (!byId.has(id)) {
            const node = new FakeNode(tag);
            node.id = id;
            byId.set(id, node);
        }
        return byId.get(id);
    };

    const root = new FakeNode('body');
    const accountBox = getOrCreate('account');
    root.append(accountBox);

    const ops = [
        { id: 'op-1', nome: 'Mario Rossi', riferimento: 'INTERNO_BANCO', stato: 'ATTIVO', email: 'segreto1@picus.test' },
        { id: 'op-2', nome: 'Mario Rossi', riferimento: 'ESTERNO_PAGATO_BANCO', stato: 'REVOCATO', email: 'segreto2@picus.test' },
        ...extraOps
    ];
    for (const op of ops) {
        const row = new FakeNode('article', { classe: 'account-row' });
        row.dataset = { id: op.id, nome: op.nome, riferimento: op.riferimento, ruolo: 'OPERATORE', stato: op.stato, email: op.email };
        accountBox.append(row);
    }

    const form = getOrCreate('riepilogo-schede', 'form');
    const annoIn = new FakeNode('input'); annoIn.name = 'anno'; annoIn.value = '2025';
    const trimIn = new FakeNode('select'); trimIn.name = 'trimestre'; trimIn.value = '1';
    const submitBtn = new FakeNode('button'); submitBtn.type = 'submit';
    form.append(annoIn, trimIn, submitBtn);
    form.elements = { anno: annoIn, trimestre: trimIn };

    const lista = getOrCreate('riepilogo-schede-lista');
    const esito = getOrCreate('riepilogo-schede-esito');
    const riprova = getOrCreate('riepilogo-schede-riprova', 'button');
    riprova.hidden = true;
    const totali = getOrCreate('riepilogo-schede-totali');
    root.append(form, esito, riprova, lista, totali);

    const doc = {
        activeElement: null,
        createElement: tag => new FakeNode(tag),
        createTextNode: text => { const n = new FakeNode('#text'); n.textContent = String(text); return n; },
        getElementById: id => byId.get(id) ?? null,
        querySelectorAll: sel => root.querySelectorAll(sel)
    };
    const prevDoc = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const prevOpt = Object.getOwnPropertyDescriptor(globalThis, 'Option');
    Object.defineProperty(globalThis, 'document', { value: doc, configurable: true });
    Object.defineProperty(globalThis, 'Option', {
        value: class extends FakeNode { constructor(t, v) { super('option'); this._text = t; this.value = v; } },
        configurable: true
    });
    t.after(() => {
        if (prevDoc) Object.defineProperty(globalThis, 'document', prevDoc); else delete globalThis.document;
        if (prevOpt) Object.defineProperty(globalThis, 'Option', prevOpt); else delete globalThis.Option;
    });
    t.mock.method(globalThis, 'fetch', fetchHandler);

    const modUrl = new URL('../../main/resources/static/js/schede-banco.js', import.meta.url);
    modUrl.searchParams.set('test', String(Math.random()));
    const { initSchedeBanco } = await import(modUrl);
    initSchedeBanco();

    return { form, annoIn, trimIn, submitBtn, lista, totali, esito, riprova };
}

test('mostra omonimi e stato dai nominativi della pagina senza leggere la rubrica, Long.MAX_VALUE nel dettaglio da JSON grezzo, zeri e nomi aggiornati senza reload', async t => {
    const chiamate = [];
    let nuovoOperatoreAttivo = false;
    const ui = await setupDom(t, async url => {
        chiamate.push(url);
        const schede = () => [
            { id: 'sch-1', operatoreId: 'op-1', trimestre: { anno: 2025, numero: 1 }, inviataIl: '2025-04-02T09:00:00Z' },
            { id: 'sch-2', operatoreId: 'op-2', trimestre: { anno: 2025, numero: 1 }, inviataIl: '2025-04-03T10:00:00Z' },
            { id: 'sch-4', operatoreId: 'op-sconosciuto', trimestre: { anno: 2025, numero: 1 }, inviataIl: '2025-04-05T10:00:00Z' },
            ...(nuovoOperatoreAttivo ? [
                { id: 'sch-3', operatoreId: 'op-nuovo', trimestre: { anno: 2025, numero: 1 }, inviataIl: '2025-04-04T10:00:00Z' }
            ] : [])
        ];
        const operatori = () => ({
            'op-1': { ...MARIO_INTERNO, stato: nuovoOperatoreAttivo ? 'REVOCATO' : 'ATTIVO' },
            'op-2': { ...MARIO_ESTERNO, stato: 'ATTIVO' },
            ...(nuovoOperatoreAttivo ? {
                'op-nuovo': { nome: 'Chiara Neri', riferimento: 'INTERNO_BANCO', stato: 'ATTIVO', omonimo: false }
            } : {})
        });
        if (url.startsWith('/api/monitoraggio/schede-operatore/ricevute/riepilogo')) {
            return Response.json({ numeroSchede: schede().length, conteggi: { donne: '9007199254740993', minori: '0' } });
        }
        if (url === '/api/monitoraggio/schede-operatore/ricevute?pagina=0&anno=2025&trimestre=1') {
            return Response.json(paginaDi(schede(), operatori()));
        }
        if (url === '/api/monitoraggio/schede-operatore/sch-1') {
            return new Response(JSON.stringify({
                sintesi: { id: 'sch-1', operatoreId: 'op-1', trimestre: { anno: 2025, numero: 1 }, inviataIl: '2025-04-02T09:00:00Z' },
                dati: {
                    nome: 'Mario', cognome: 'Rossi', luogoNascita: 'Napoli', dataNascita: '1985-01-01',
                    codiceFiscale: 'RSSMRA85A01F839K', qualifica: 'Educatore', tipologiaContratto: 'Dipendente',
                    areaLivello: 'Profilo "D1" 9223372036854775807', conteggi: { __V1__: 0 }
                }
            }).replace('"conteggi":{"__V1__":0}',
                '"ore":9999999999999.999999,"costoOrarioLordo":20.00,"conteggi":{"donne":9223372036854775807,"minori":0}'), {
                status: 200,
                headers: { 'Content-Type': 'application/json' }
            });
        }
        throw new Error('URL imprevisto: ' + url);
    });

    await ui.form.dispatch('submit');
    await attendiCoda();
    assert.match(ui.lista.textContent, /Mario Rossi/);
    assert.doesNotMatch(ui.lista.textContent, /Chiara Neri|Account revocato/);
    nuovoOperatoreAttivo = true;
    await ui.form.dispatch('submit');
    await attendiCoda();
    assert.equal(chiamate.filter(url => url.startsWith('/api/utenze/rubrica?')).length, 0);
    assert.match(ui.lista.textContent, /Interno del Banco/);
    assert.match(ui.lista.textContent, /Esterno pagato dal Banco/);
    assert.equal(ui.lista.hidden, false);
    const txt = ui.lista.textContent;
    assert.match(txt, /Mario Rossi/);
    assert.match(txt, /Chiara Neri/);
    assert.match(txt, /Operatore \(op-sconosciuto\)/);
    assert.match(txt, /ID account op-sconosciuto/);
    assert.match(txt, /ID account op-1/);
    assert.match(txt, /ID account op-2/);
    assert.match(txt, /Account revocato/);
    assert.doesNotMatch(txt, /segreto1@picus\.test/);
    assert.doesNotMatch(txt, /9007199254740993|Voce dichiarata/);
    assert.equal(ui.totali.hidden, false);
    assert.match(ui.totali.textContent, /1º trimestre 2025, 4 schede ricevute/);
    assert.match(ui.totali.textContent, /9007199254740993/);
    assert.match(ui.totali.textContent, /minori0/);
    assert.match(ui.totali.textContent, /Totali dichiarati per voce: le categorie sovrapponibili restano distinte/);
    assert.match(ui.totali.textContent, /Una persona può rientrare in più voci; lo 0 è un valore dichiarato/);

    const toggles = ui.lista.querySelectorAll('button').filter(b => b.textContent === 'Apri');
    assert.equal(toggles.length, 4);
    await toggles[0].dispatch('click');
    assert.equal(toggles[0].textContent, 'Chiudi');
    const detailTxt = ui.lista.textContent;
    assert.match(detailTxt, /RSSMRA85A01F839K/);
    assert.match(detailTxt, /donne9223372036854775807/);
    assert.match(detailTxt, /9999999999999\.999999/);
    assert.match(detailTxt, /20\.00 €/);
    assert.match(detailTxt, /Profilo "D1" 9223372036854775807/);
    assert.doesNotMatch(detailTxt, /9223372036854776000/);
    assert.doesNotMatch(detailTxt, /Firma/);
});

test('distingue assenza schede da schede presenti senza voci rendicontabili', async t => {
    let modo = 'vuoto';
    const ui = await setupDom(t, async url => {
        if (url.startsWith('/api/monitoraggio/schede-operatore/ricevute?')) {
            assert.equal(modo, 'senza-voci', 'senza schede ricevute l’elenco non si chiede');
            return Response.json(paginaDi([
                { id: 'sch-1', operatoreId: 'op-1', trimestre: { anno: 2025, numero: 2 }, inviataIl: '2025-07-01T08:00:00Z' }],
            { 'op-1': MARIO_INTERNO }));
        }
        if (modo === 'vuoto') return Response.json({ numeroSchede: 0, conteggi: {} });
        return Response.json({ numeroSchede: 1, conteggi: {} });
    });

    await ui.form.dispatch('submit');
    await attendiCoda();
    assert.match(ui.lista.textContent, /Nessuna scheda ricevuta per il trimestre selezionato/);
    assert.match(ui.totali.textContent, /Nessuna scheda ricevuta per il trimestre selezionato/);
    assert.doesNotMatch(ui.totali.textContent, /nessuna voce rendicontabile/);

    modo = 'senza-voci';
    await ui.form.dispatch('submit');
    await attendiCoda();
    assert.match(ui.lista.textContent, /Mario Rossi/);
    assert.match(ui.totali.textContent, /nessuna voce rendicontabile nei totali/);
});

test('scarta risposte tardive di riepilogo e dettaglio al cambio periodo e gestisce 401/503', async t => {
    const p1 = Promise.withResolvers();
    const d1 = Promise.withResolvers();
    let modo = 'p1';
    const ui = await setupDom(t, async url => {
        if (url.includes('trimestre=1')) return p1.promise;
        if (url.includes('/ricevute/riepilogo?') && url.includes('trimestre=2')) {
            return Response.json({ numeroSchede: 1, conteggi: { donne: '2' } });
        }
        if (url.includes('/ricevute?') && url.includes('trimestre=2')) return Response.json(paginaDi([
            { id: 'sch-2', operatoreId: 'op-2', trimestre: { anno: 2025, numero: 2 }, inviataIl: '2025-07-02T09:00:00Z' }],
        { 'op-2': MARIO_ESTERNO }));
        if (url.includes('/sch-2')) return d1.promise;
        if (modo === 'err503') return Response.json({}, { status: 503 });
        return new Response(null, { status: 401 });
    });

    const f1 = ui.form.dispatch('submit');
    assert.equal(ui.submitBtn.disabled, true);
    ui.trimIn.value = '2';
    await ui.form.dispatch('input');
    assert.equal(ui.lista.hidden, true);
    assert.equal(ui.totali.hidden, true);
    assert.equal(ui.submitBtn.disabled, false);
    await ui.form.dispatch('submit');
    p1.resolve(Response.json({ numeroSchede: 1, conteggi: { donne: '999' } }));
    await f1;
    await attendiCoda();
    assert.doesNotMatch(ui.totali.textContent, /999/);
    assert.match(ui.lista.textContent, /Account revocato/);

    const toggle = ui.lista.querySelectorAll('button').find(b => b.textContent === 'Apri');
    const articolo = ui.lista.querySelectorAll('.report-record')[0];
    const dettaglioObsoleto = toggle.dispatch('click');
    ui.trimIn.value = '3';
    await ui.form.dispatch('input');
    d1.resolve(Response.json({
        sintesi: { id: 'sch-2', operatoreId: 'op-2', trimestre: { anno: 2025, numero: 2 }, inviataIl: '2025-07-02T09:00:00Z' },
        dati: { nome: 'VECCHIO', cognome: 'TARDIVO', conteggi: {} }
    }));
    await dettaglioObsoleto;
    assert.equal(ui.lista.hidden, true);
    assert.doesNotMatch(ui.lista.textContent, /TARDIVO/);
    assert.doesNotMatch(articolo.textContent, /TARDIVO/);

    modo = 'err503';
    await ui.form.dispatch('submit');
    assert.equal(ui.riprova.hidden, false);

    modo = 'err401';
    await ui.riprova.dispatch('click');
    assert.match(ui.esito.textContent, /sessione/i);
    assert.match(ui.esito.textContent, /Accedi di nuovo/);
});

test('mostra riepilogo e totali senza aspettare la pagina delle schede; un titolare senza nominativo resta per ID', async t => {
    const pagina = Promise.withResolvers();
    const chiamate = [];
    const ui = await setupDom(t, async url => {
        chiamate.push(url);
        if (url.startsWith('/api/monitoraggio/schede-operatore/ricevute/riepilogo')) {
            return Response.json({ numeroSchede: 450, conteggi: { donne: '7' } });
        }
        if (url.startsWith('/api/monitoraggio/schede-operatore/ricevute?')) return pagina.promise;
        throw new Error('URL imprevisto: ' + url);
    });

    await ui.form.dispatch('submit');
    await attendiCoda();
    assert.equal(ui.totali.hidden, false);
    assert.match(ui.totali.textContent, /1º trimestre 2025, 450 schede ricevute/);
    assert.match(ui.totali.textContent, /donne7/);
    assert.equal(ui.esito.textContent, '');

    pagina.resolve(Response.json({ ...paginaDi([
        { id: 'sch-1', operatoreId: 'op-1', trimestre: { anno: 2025, numero: 1 }, inviataIl: '2025-04-02T09:00:00Z' },
        { id: 'sch-9', operatoreId: 'op-ignoto', trimestre: { anno: 2025, numero: 1 }, inviataIl: '2025-04-03T09:00:00Z' }
    ], { 'op-1': { ...MARIO_INTERNO, omonimo: false } }), totale: 450 }));
    await attendiCoda();
    const testo = ui.lista.textContent;
    assert.match(testo, /Mario Rossi/);
    assert.doesNotMatch(testo, /ID account op-1/, 'senza omonimi il nome basta');
    assert.match(testo, /Operatore \(op-ignoto\)/);
    assert.match(testo, /ID account op-ignoto/);
    assert.deepEqual(chiamate.filter(url => !url.includes('/schede-operatore/ricevute')), [],
        'nessuna lettura della rubrica');
});
