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
    const ricerca = controllo();
    const bottone = controllo({ disabled: false });
    const stato = controllo();
    const errore = controllo();
    const esito = controllo();
    const elementi = {
        '#nuova-opt-cerca-comune': ricerca,
        '#nuova-opt-aiuto-comune': stato,
        '#nuova-opt-errore-comune': errore,
        'button[type="submit"]': bottone,
        '.picus-esito': esito
    };
    const form = controllo({
        elements: { comune },
        querySelector: selettore => elementi[selettore],
        querySelectorAll: () => [ricerca, comune],
        reset() { this.dispatchEvent(new Event('reset')); }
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
    return { ricerca, comune, stato, errore, richieste, form };
}

test('seleziona un comune cercato per nome e invia il codice di catalogo, con provincia distinguibile', async t => {
    const { ricerca, comune, stato, richieste, form } = preparaModulo(t);
    ricerca.value = 'San Nicola';
    await ricerca.dispatchEvent(new Event('input'));

    assert.deepEqual(comune.options.slice(1).map(opzione => opzione.textContent), [
        'San Nicola Baronia — Provincia di Avellino (AV)',
        'San Nicola la Strada — Provincia di Caserta (CE)'
    ]);
    comune.value = '061078';
    await comune.dispatchEvent(new Event('change'));
    assert.match(stato.textContent, /Provincia di Caserta/);
    await form.dispatchEvent(new Event('submit', { cancelable: true }));

    assert.deepEqual(richieste.map(({ url }) => url), ['/api/auth/csrf', '/api/opt']);
    assert.equal(JSON.parse(richieste[1].body).comune, '061078');
    assert.equal(comune.value, '');
});

test('la ricerca senza una nuova selezione e un codice estraneo al catalogo non inviano la creazione', async t => {
    const { ricerca, comune, errore, richieste, form } = preparaModulo(t);
    comune.value = 'napoli';
    await comune.dispatchEvent(new Event('change'));

    ricerca.value = '';
    await ricerca.dispatchEvent(new Event('input'));
    ricerca.value = 'Napoli';
    await ricerca.dispatchEvent(new Event('input'));
    await form.dispatchEvent(new Event('submit', { cancelable: true }));
    assert.equal(comune.getAttribute('aria-invalid'), 'true');
    assert.match(errore.textContent, /seleziona un comune/i);

    comune.value = '999999';
    await form.dispatchEvent(new Event('submit', { cancelable: true }));
    assert.deepEqual(richieste, []);
    assert.equal(comune.focalizzato, true);
});
