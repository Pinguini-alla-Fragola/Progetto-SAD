import test from 'node:test';
import assert from 'node:assert/strict';

const dati = { misuraId: 1, tipoDestinatario: 'PERSONA', comuneCodice: 'napoli', description: 'Esigenza sintetica' };
const originali = Object.fromEntries(['document', 'sessionStorage', 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));

async function pagina(t, storage, fetch, utente = 'opt-a', token = 'csrf-' + utente) {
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
    form.dataset = { utente, csrfHeader: 'X-CSRF-TOKEN', csrfParametro: '_csrf' };
    form.elements = Object.fromEntries(Object.entries(dati).map(([nome, value]) => [nome, { value, selectedOptions: [{ textContent: String(value) }], focus() {} }]));
    const persone = {
        value: '', disabled: false, validity: { badInput: false }, attributi: new Map(), eventi: {},
        addEventListener(nome, azione) { this.eventi[nome] = azione; },
        setAttribute(nome, valore) { this.attributi.set(nome, valore); },
        removeAttribute(nome) { this.attributi.delete(nome); },
        focus() { globalThis.document.activeElement = this; }
    };
    form.elements.namedItem = nome => nome === '_csrf' ? { value: token } : nome === 'personeNucleo' ? persone : null;
    form.persone = persone;
    form.reset = () => Object.assign(form.elements.description, { value: '' });
    nodo('btnInvia').disabled = true;
    // Come nella pagina vera, non esiste uno spazio d'errore per ciò che non è un campo del modulo.
    const getElementById = id => id === 'errore-richiesta' ? null : nodo(id);
    for (const [nome, value] of Object.entries({ document: { getElementById }, sessionStorage: storage, fetch })) {
        Object.defineProperty(globalThis, nome, { value, configurable: true, writable: true });
        t.after(() => originali[nome] ? Object.defineProperty(globalThis, nome, originali[nome]) : delete globalThis[nome]);
    }
    const { avviaNuovaRichiesta } = await import('../../main/resources/static/js/nuova-richiesta.js?test=' + crypto.randomUUID());
    avviaNuovaRichiesta();
    return { nodo, form, invia: () => form.eventi.submit({ preventDefault() {} }), nuovo: () => nodo('nuovo-invio').eventi.click() };
}

function memoria() {
    const valori = new Map();
    return { getItem: k => valori.get(k) ?? null, setItem: (k, v) => valori.set(k, v), removeItem: k => valori.delete(k), valori };
}


globalThis.CSS ??= { escape: valore => valore };
const csrfOk = () => Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });

test('nucleo familiare: il conteggio entra nel corpo come numero e nell’impronta dell’invio', async t => {
    const corpi = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return csrfOk();
        corpi.push(JSON.parse(options.body));
        return Response.json({ id: 'pratica' });
    };
    const p = await pagina(t, memoria(), fetch);
    p.form.elements.tipoDestinatario.value = 'NUCLEO';
    await p.form.eventi.change({ target: { name: 'tipoDestinatario' } });
    assert.equal(p.nodo('campo-persone-nucleo').hidden, false);
    assert.equal(p.form.persone.disabled, false);
    p.form.persone.value = '3';
    await p.invia();
    assert.equal(corpi[0].personeNucleo, 3);
});

test('persona: il campo sparisce, si disattiva e il conteggio non viene inviato', async t => {
    const corpi = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return csrfOk();
        corpi.push(JSON.parse(options.body));
        return Response.json({ id: 'pratica' });
    };
    const p = await pagina(t, memoria(), fetch);
    p.form.elements.tipoDestinatario.value = 'NUCLEO';
    await p.form.eventi.change({ target: { name: 'tipoDestinatario' } });
    p.form.persone.value = '4';
    p.form.elements.tipoDestinatario.value = 'PERSONA';
    await p.form.eventi.change({ target: { name: 'tipoDestinatario' } });
    assert.equal(p.nodo('campo-persone-nucleo').hidden, true);
    assert.equal(p.form.persone.disabled, true);
    await p.invia();
    assert.equal('personeNucleo' in corpi[0], false);
});

test('nucleo: un conteggio non valido si ferma nel browser con il testo del server, senza invio', async t => {
    const corpi = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return csrfOk();
        corpi.push(JSON.parse(options.body));
        return Response.json({ id: 'pratica' });
    };
    const p = await pagina(t, memoria(), fetch);
    p.form.elements.tipoDestinatario.value = 'NUCLEO';
    await p.form.eventi.change({ target: { name: 'tipoDestinatario' } });
    for (const valore of ['0', '-2', '2.5', '2147483648']) {
        p.form.persone.value = valore;
        await p.invia();
        assert.equal(p.nodo('errore-personeNucleo').textContent, 'Indica un numero intero di persone, almeno 1', valore);
        assert.equal(p.form.persone.attributi.get('aria-invalid'), 'true');
        assert.equal(globalThis.document.activeElement, p.form.persone);
    }
    p.form.persone.value = '';
    p.form.persone.validity.badInput = true;
    await p.invia();
    assert.deepEqual(corpi, []);

    p.form.persone.eventi.input();
    assert.equal(p.nodo('errore-personeNucleo').textContent, '');
    assert.equal(p.form.persone.attributi.has('aria-invalid'), false);
    p.form.persone.validity.badInput = false;
    await p.invia();
    assert.equal('personeNucleo' in corpi[0], false);
});

test('errori del server: sul campo se c’è, altrimenti nel messaggio generale', async t => {
    const risposte = [
        { campi: { personeNucleo: 'Il numero di persone si indica solo per un nucleo familiare' } },
        { campi: { richiesta: 'Dato non ammesso: personeNucleo' } }
    ];
    const fetch = async url => {
        if (url.endsWith('/csrf')) return csrfOk();
        return Response.json({ codice: 'BAD_REQUEST', messaggio: 'Controlla i campi della richiesta', ...risposte.shift() }, { status: 400 });
    };
    const p = await pagina(t, memoria(), fetch);
    p.form.elements.tipoDestinatario.value = 'NUCLEO';
    await p.form.eventi.change({ target: { name: 'tipoDestinatario' } });
    p.form.persone.value = '3';
    await p.invia();
    assert.equal(p.nodo('errore-personeNucleo').textContent, 'Il numero di persone si indica solo per un nucleo familiare');
    assert.equal(p.nodo('errore-invio').textContent, 'Controlla i campi della richiesta');

    await p.invia();
    assert.equal(p.nodo('errore-invio').textContent, 'Controlla i campi della richiesta Dato non ammesso: personeNucleo');
});

test('503 con il codice del rifiuto certo: richiesta non creata, modulo compilato e modificabile, nuovo invio possibile', async t => {
    const storage = memoria();
    const chiavi = [];
    let primo = true;
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return csrfOk();
        chiavi.push(options.headers['Idempotency-Key']);
        if (primo) {
            primo = false;
            return Response.json({ codice: 'RICHIESTA_NON_REGISTRATA', messaggio: 'Non riusciamo a inviare la richiesta in questo momento: riprova tra qualche minuto', campi: {} }, { status: 503 });
        }
        return Response.json({ id: 'pratica' });
    };
    const p = await pagina(t, storage, fetch);
    await p.invia();
    assert.match(p.nodo('errore-invio').textContent, /riprova tra qualche minuto/);
    assert.equal(p.nodo('invio-incerto').hidden, true, 'nessun invio da verificare: la richiesta non esiste');
    assert.equal(p.nodo('campi-invio').disabled, false, 'i dati restano modificabili');
    assert.equal(p.nodo('btnInvia').textContent, 'Invia richiesta');
    assert.equal(p.form.elements.description.value, 'Esigenza sintetica', 'il modulo resta compilato');
    assert.equal(storage.valori.size, 0, 'nessun riferimento pendente');
    p.form.elements.description.value = 'Altro testo';
    await p.invia();
    assert.equal(chiavi.length, 2);
    assert.equal(p.nodo('conferma').hidden, false);
});

test('503 generico, anche con un messaggio: la richiesta potrebbe esistere, quindi si riprova con la stessa chiave', async t => {
    const storage = memoria();
    const chiavi = [];
    let primo = true;
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return csrfOk();
        chiavi.push(options.headers['Idempotency-Key']);
        if (primo) {
            primo = false;
            // Il server ha salvato la richiesta, ma al browser arriva un 503 generico al posto dell'esito.
            return Response.json({ codice: 'SERVICE_UNAVAILABLE', messaggio: 'Servizio temporaneamente non disponibile', campi: {} }, { status: 503 });
        }
        return Response.json({ id: 'pratica' });
    };
    const p = await pagina(t, storage, fetch);
    await p.invia();
    assert.equal(p.nodo('invio-incerto').hidden, false, 'l’invio va verificato');
    assert.equal(p.nodo('campi-invio').disabled, true, 'i dati non cambiano finché l’invio non è verificato');
    assert.equal(p.nodo('btnInvia').textContent, 'Riprova lo stesso invio');
    assert.equal(storage.valori.size, 1, 'il riferimento all’invio resta in memoria');
    await p.invia();
    assert.equal(chiavi.length, 2);
    assert.equal(chiavi[1], chiavi[0], 'stessa chiave: il server restituisce la richiesta già salvata invece di crearne un’altra');
    assert.equal(p.nodo('conferma').hidden, false);
});
