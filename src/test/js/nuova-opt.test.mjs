import test from 'node:test';
import assert from 'node:assert/strict';

globalThis.document = { addEventListener() {}, getElementById() { return null; } };
const area = await import('../../main/resources/static/js/nuova-opt.js');
delete globalThis.document;

function controllo(proprieta = {}) {
    const eventi = new Map();
    const attributi = new Map();
    return Object.assign({
        value: '',
        textContent: '',
        dataset: {},
        setAttribute: (nome, valore) => attributi.set(nome, valore),
        removeAttribute: nome => attributi.delete(nome),
        getAttribute: nome => attributi.get(nome),
        focus() { this.focalizzato = true; },
        addEventListener(nome, callback) {
            if (!eventi.has(nome)) eventi.set(nome, []);
            eventi.get(nome).push(callback);
        },
        async dispatchEvent(evento) {
            for (const callback of eventi.get(evento.type) ?? []) await callback(evento);
        }
    }, proprieta);
}

function opzione(value, nome, territorio) {
    return controllo({ value, textContent: `${nome} — ${territorio}`, dataset: { nome, territorio } });
}

function preparaModulo(t, rispondi = () => Response.json({ messaggio: 'Organizzazione registrata.' })) {
    assert.equal(typeof area.collegaModuloNuovaOpt, 'function', 'la dashboard deve collegare il modulo Nuova OPT');
    const avellino = opzione('064085', 'San Nicola Baronia', 'Provincia di Avellino (AV)');
    const caserta = opzione('061078', 'San Nicola la Strada', 'Provincia di Caserta (CE)');
    const napoli = opzione('napoli', 'Napoli', 'Città metropolitana di Napoli (NA)');
    const comune = controllo({
        options: [controllo(), avellino, caserta, napoli],
        replaceChildren(...figli) { this.options = figli; }
    });
    const bottone = controllo({ disabled: false });
    const errore = controllo();
    const esito = controllo();
    const elementi = {
        '#nuova-opt-errore-comune': errore,
        'button[type="submit"]': bottone,
        '.picus-esito': esito
    };
    const form = controllo({
        elements: { comune },
        querySelector: selettore => elementi[selettore],
        querySelectorAll: () => [comune],
        reset() { this.svuotato = true; this.dispatchEvent(new Event('reset')); }
    });
    const globali = {
        document: { createElement: () => controllo() },
        FormData: class { *[Symbol.iterator]() { yield ['comune', comune.value]; } }
    };
    for (const [nome, valore] of Object.entries(globali)) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]);
    }
    const richieste = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        richieste.push({ url, body: opzioni.body });
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' });
        return rispondi();
    });
    area.collegaModuloNuovaOpt(form, async () => {});
    return { comune, errore, richieste, form };
}

test('invia il codice di catalogo del comune scelto e svuota il modulo', async t => {
    const { comune, richieste, form } = preparaModulo(t);
    comune.value = '061078';
    await comune.dispatchEvent(new Event('change'));
    await form.dispatchEvent(new Event('submit', { cancelable: true }));

    assert.deepEqual(richieste.map(({ url }) => url), ['/api/auth/csrf', '/api/opt']);
    assert.equal(JSON.parse(richieste[1].body).comune, '061078');
    assert.equal(form.svuotato, true);
});

test('senza un comune scelto o con un codice estraneo al catalogo non invia la creazione', async t => {
    const { comune, errore, richieste, form } = preparaModulo(t);
    comune.value = '';
    await form.dispatchEvent(new Event('submit', { cancelable: true }));
    assert.equal(comune.getAttribute('aria-invalid'), 'true');
    assert.match(errore.textContent, /seleziona un comune/i);

    comune.value = '999999';
    await form.dispatchEvent(new Event('submit', { cancelable: true }));
    assert.deepEqual(richieste, []);
    assert.equal(comune.focalizzato, true);
});
