import test from 'node:test';
import assert from 'node:assert/strict';

// Messaggi mostrati dalla pagina /recupera (US #33): conferma della richiesta, cambio riuscito, link non più valido
// con invito a una nuova richiesta, password da correggere sul campo. Il DOM è finto e scritto a mano; fetch è
// sostituito per rispondere come il backend.

const CONFERMA = "Se l'indirizzo corrisponde a un account attivo, riceverai un link per scegliere una nuova password. Il link vale 15 minuti.";
const LINK_NON_VALIDO = 'Il link non è valido, è scaduto oppure è già stato utilizzato. Richiedine uno nuovo.';

class Elemento {
    constructor(proprieta = {}) {
        this.textContent = '';
        this.hidden = false;
        this.disabled = false;
        this.attributi = {};
        this.ascoltatori = {};
        this.messoAFuoco = 0;
        Object.assign(this, proprieta);
    }

    setAttribute(nome, valore) { this.attributi[nome] = String(valore); }
    removeAttribute(nome) { delete this.attributi[nome]; }
    focus() { this.messoAFuoco++; }
    addEventListener(evento, azione) { this.ascoltatori[evento] = azione; }
}

/** Modulo finto: risponde ai selettori usati da recupero.js e conta i reset. */
function modulo(endpoint, figli, campi = {}) {
    const fieldset = new Elemento();
    const pulsante = new Elemento();
    return new Elemento({
        dataset: { endpoint },
        elements: campi,
        reset() { this.azzerato = (this.azzerato || 0) + 1; },
        querySelector(selettore) {
            if (selettore === 'fieldset') return fieldset;
            if (selettore === 'button[type="submit"]') return pulsante;
            return figli[selettore];
        },
        get fieldset() { return fieldset; },
        get pulsante() { return pulsante; }
    });
}

let caricamenti = 0;

/** Installa il DOM finto, sostituisce fetch e carica una copia nuova del modulo della pagina. */
async function caricaPagina(t, elementi, rispondi, { navigazioni = [], richieste = [] } = {}) {
    const documento = { getElementById: id => elementi[id] ?? null };
    for (const [nome, valore] of Object.entries({
        document: documento,
        location: { replace: url => navigazioni.push(url) },
        window: new EventTarget()
    })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]);
    }

    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        richieste.push(url);
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' });
        chiamate.push({ url, ...opzioni, corpo: JSON.parse(opzioni.body) });
        return rispondi(url);
    });
    await import(`../../main/resources/static/js/recupero.js?pagina=${++caricamenti}`);
    return chiamate;
}

async function invia(form) {
    let impedito = false;
    await form.ascoltatori.submit({ preventDefault() { impedito = true; } });
    assert.ok(impedito, 'il modulo non deve ricaricare la pagina');
}

/** FormData finto: Node non accetta un modulo come argomento. */
function formDataFinto(t, valori) {
    const precedente = globalThis.FormData;
    globalThis.FormData = class { [Symbol.iterator]() { return Object.entries(valori)[Symbol.iterator](); } };
    t.after(() => { globalThis.FormData = precedente; });
}

function paginaRichiesta() {
    const esito = new Elemento();
    const form = modulo('/api/auth/recupera', {});
    return { form, esito, elementi: { 'richiesta-recupero': form, esito } };
}

function paginaCambio() {
    const esito = new Elemento();
    const errore = new Elemento({ hidden: true });
    const nuovaRichiesta = new Elemento({ hidden: true });
    const password = new Elemento({ value: 'Password-nuova-2026' });
    const conferma = new Elemento({ value: password.value });
    const erroreConferma = new Elemento();
    const token = new Elemento({ value: 'token-del-link' });
    const form = modulo('/api/auth/recupera/conferma', {}, { nuovaPassword: password, confermaPassword: conferma, token });
    return {
        form, esito, errore, erroreConferma, nuovaRichiesta, password, conferma,
        elementi: {
            'cambio-password': form, esito, 'errore-password': errore,
            'errore-conferma-password': erroreConferma, 'nuova-richiesta': nuovaRichiesta
        }
    };
}

test('richiesta del link: invia l\'email con il token CSRF e mostra la conferma del server', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const pagina = paginaRichiesta();
    const chiamate = await caricaPagina(t, pagina.elementi, () => Response.json({ messaggio: CONFERMA }));

    await invia(pagina.form);

    assert.equal(chiamate.length, 1);
    assert.equal(chiamate[0].url, '/api/auth/recupera');
    assert.equal(chiamate[0].method, 'POST');
    assert.equal(chiamate[0].headers['X-CSRF-TOKEN'], 'prova');
    assert.deepEqual(chiamate[0].corpo, { email: 'utente@picus.test' });
    assert.equal(pagina.esito.textContent, CONFERMA);
    assert.equal(pagina.form.azzerato, 1);
    assert.equal(pagina.form.pulsante.disabled, false);
});

test('richiesta del link oltre il limite: messaggio dedicato e nessun reset del modulo', async t => {
    formDataFinto(t, { email: 'utente@picus.test' });
    const pagina = paginaRichiesta();
    await caricaPagina(t, pagina.elementi, () => Response.json({ messaggio: 'dal server' }, { status: 429 }));

    await invia(pagina.form);

    assert.equal(pagina.esito.textContent, 'Hai fatto troppe richieste per questo indirizzo. Riprova tra qualche minuto.');
    assert.equal(pagina.form.azzerato, undefined);
    assert.equal(pagina.form.pulsante.disabled, false);
});

test('cambio riuscito: invia la password una sola volta e torna all’URL di accesso senza dati', async t => {
    const pagina = paginaCambio();
    const navigazioni = [];
    const chiamate = await caricaPagina(t, pagina.elementi,
        () => Response.json({ messaggio: 'Password cambiata. Ora puoi accedere con la nuova password.' }), { navigazioni });

    await invia(pagina.form);

    assert.equal(chiamate[0].url, '/api/auth/recupera/conferma');
    assert.deepEqual(chiamate[0].corpo, { token: 'token-del-link', nuovaPassword: 'Password-nuova-2026' });
    assert.deepEqual(navigazioni, ['/login']);
    assert.equal(pagina.form.fieldset.disabled, true);
    assert.equal(pagina.form.pulsante.disabled, true);
    assert.equal(pagina.nuovaRichiesta.hidden, true);
    assert.equal(pagina.form.azzerato, 1);
});

test('una conferma diversa blocca ogni richiesta, anche tentando l’invio da tastiera', async t => {
    const pagina = paginaCambio();
    pagina.conferma.value += '!';
    const richieste = [];
    await caricaPagina(t, pagina.elementi, () => Response.json({}), { richieste });

    assert.equal(pagina.form.pulsante.disabled, true);
    await invia(pagina.form);

    assert.deepEqual(richieste, []);
    assert.equal(pagina.conferma.attributi['aria-invalid'], 'true');
    assert.match(pagina.erroreConferma.textContent, /non coincidono/);
    assert.equal(pagina.conferma.messoAFuoco, 1);
    assert.equal(pagina.form.fieldset.disabled, false);
});

test('una conferma vuota blocca l’invio e incollare il valore corretto riattiva il salvataggio', async t => {
    const pagina = paginaCambio();
    pagina.conferma.value = '';
    const richieste = [];
    await caricaPagina(t, pagina.elementi, () => Response.json({}), { richieste });

    assert.equal(pagina.form.pulsante.disabled, true);
    await invia(pagina.form);
    assert.deepEqual(richieste, []);
    assert.equal(pagina.erroreConferma.textContent, '');

    pagina.conferma.value = pagina.password.value;
    pagina.conferma.ascoltatori.input();
    assert.equal(pagina.form.pulsante.disabled, false);
    assert.equal(pagina.conferma.attributi['aria-invalid'], undefined);
});

test('link scaduto o già usato (410): messaggio del server, modulo chiuso e invito a una nuova richiesta', async t => {
    const pagina = paginaCambio();
    await caricaPagina(t, pagina.elementi, () => Response.json({ messaggio: LINK_NON_VALIDO }, { status: 410 }));

    await invia(pagina.form);

    assert.equal(pagina.esito.textContent, LINK_NON_VALIDO);
    assert.equal(pagina.nuovaRichiesta.hidden, false);
    assert.equal(pagina.form.fieldset.disabled, true);
    assert.equal(pagina.form.azzerato, 1, 'la password digitata va svuotata');
});

test('errore di rete: resta nel recupero e può riprovare con la stessa password', async t => {
    const pagina = paginaCambio();
    const navigazioni = [];
    await caricaPagina(t, pagina.elementi, () => { throw new TypeError('Failed to fetch'); }, { navigazioni });

    await invia(pagina.form);

    assert.deepEqual(navigazioni, []);
    assert.match(pagina.esito.textContent, /riprova/i);
    assert.equal(pagina.form.pulsante.disabled, false);
    assert.equal(pagina.form.azzerato, undefined);
});

test('una risposta senza conferma non reindirizza e conserva la possibilità di riprovare', async t => {
    const pagina = paginaCambio();
    const navigazioni = [];
    await caricaPagina(t, pagina.elementi, () => new Response(null, { status: 204 }), { navigazioni });

    await invia(pagina.form);

    assert.deepEqual(navigazioni, []);
    assert.match(pagina.esito.textContent, /riprova/i);
    assert.equal(pagina.form.pulsante.disabled, false);
    assert.equal(pagina.form.azzerato, undefined);
});

test('password da correggere (400): errore sul campo, modulo ancora attivo per riprovare con lo stesso link', async t => {
    const pagina = paginaCambio();
    const cosaCorreggere = 'La password deve contenere almeno 12 caratteri.';
    await caricaPagina(t, pagina.elementi, () => Response.json(
        { messaggio: cosaCorreggere, campi: { nuovaPassword: cosaCorreggere } }, { status: 400 }));

    await invia(pagina.form);

    assert.equal(pagina.errore.textContent, cosaCorreggere);
    assert.equal(pagina.errore.hidden, false);
    assert.equal(pagina.password.attributi['aria-invalid'], 'true');
    assert.equal(pagina.password.messoAFuoco, 1);
    assert.equal(pagina.form.fieldset.disabled, false);
    assert.equal(pagina.form.pulsante.disabled, false);
    assert.equal(pagina.form.azzerato, undefined);
    assert.equal(pagina.nuovaRichiesta.hidden, true);
    assert.equal(pagina.esito.textContent, '');
});
