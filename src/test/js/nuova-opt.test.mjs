import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';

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
    const bottone = new NodoFinto('button');
    const errore = controllo();
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    const elementi = {
        '#nuova-opt-errore-comune': errore,
        'button[type="submit"]': bottone,
        '.picus-esito': esito
    };
    const form = controllo({
        elements: { comune },
        querySelector: selettore => elementi[selettore],
        querySelectorAll: selettore => ({ '.form-control': [comune], '.picus-esito': [esito] }[selettore] ?? []),
        reset() { this.svuotato = true; this.dispatchEvent(new Event('reset')); }
    });
    sostituisciGlobali(t, {
        document: {
            createElement: tag => new NodoFinto(tag),
            createElementNS: (_, tag) => new NodoFinto(tag),
            createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: testo })
        },
        FormData: class { *[Symbol.iterator]() { yield ['comune', comune.value]; } }
    });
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
    assert.equal(form.querySelector('button[type="submit"]').textContent, 'Registrata', 'la conferma è sul pulsante');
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

// Issue #279: il rifiuto del comune da parte del server resta associato al campo Comune.

const comuneRifiutato = () => Response.json(
    { messaggio: 'Il comune selezionato non è valido.', campi: { comune: 'Il comune selezionato non è valido.' } },
    { status: 400 });

test('il rifiuto del comune da parte del server compare sul campo Comune e non svuota il modulo', async t => {
    const { comune, errore, richieste, form } = preparaModulo(t, comuneRifiutato);
    comune.value = '061078';
    await form.dispatchEvent(new Event('submit', { cancelable: true }));

    assert.equal(richieste.filter(({ url }) => url === '/api/opt').length, 1);
    assert.equal(errore.textContent, 'Il comune selezionato non è valido.');
    assert.equal(comune.getAttribute('aria-invalid'), 'true');
    assert.equal(comune.focalizzato, true);
    assert.equal(form.svuotato, undefined, 'i dati inseriti restano da correggere');
    assert.equal(form.querySelector('.picus-esito').textContent, '', 'l\'errore non è ripetuto nell\'esito generale');
    assert.equal(form.querySelector('button[type="submit"]').disabled, false);
});

test('scegliere un altro comune dopo il rifiuto cancella l\'errore dal campo', async t => {
    const { comune, errore, form } = preparaModulo(t, comuneRifiutato);
    comune.value = '061078';
    await form.dispatchEvent(new Event('submit', { cancelable: true }));
    assert.notEqual(errore.textContent, '');

    comune.value = '064085';
    await comune.dispatchEvent(new Event('change'));

    assert.equal(errore.textContent, '');
    assert.equal(comune.getAttribute('aria-invalid'), undefined);
});

test('un errore del server su un altro campo va sotto quel campo, non sul comune né accanto al pulsante', async t => {
    const emailUsata = 'Esiste già un account associato a questa email.';
    const { comune, errore, form } = preparaModulo(t, () => Response.json(
        { messaggio: emailUsata, campi: { email: emailUsata } }, { status: 400 }));
    const etichetta = new NodoFinto('label');
    const email = {
        tagName: 'INPUT', setAttribute(nome, valore) { this[nome] = valore; }, focus() { this.focalizzato = true; },
        closest: () => etichetta
    };
    form.elements.namedItem = nome => (nome === 'email' ? email : null);
    comune.value = 'napoli';
    await form.dispatchEvent(new Event('submit', { cancelable: true }));

    assert.equal(errore.textContent, '');
    assert.equal(comune.getAttribute('aria-invalid'), undefined);
    assert.equal(email['aria-invalid'], 'true');
    assert.equal(email.focalizzato, true);
    assert.equal(etichetta.children.at(-1)?.textContent, emailUsata, 'il messaggio sta sotto il campo');
    assert.equal(form.querySelector('.picus-esito').textContent, '', 'e non si ripete accanto al pulsante');
});

test('la scelta «Una alla volta» / «Da file CSV» mostra solo il modulo della modalità, e il report solo con il CSV', async () => {
    const radice = new NodoFinto('div', { classe: 'modi-creazione' });
    const scelta = Object.assign(new NodoFinto('select'), { value: 'una', closest: () => radice });
    const una = Object.assign(new NodoFinto('form'), { dataset: { modo: 'una' } });
    const csv = Object.assign(new NodoFinto('form'), { dataset: { modo: 'csv' }, hidden: true });
    const rapporto = new NodoFinto('div', { id: 'rapporto-csv', classe: 'rapporto-csv' });
    rapporto.append(new NodoFinto('article'));
    radice.append(scelta, una, csv, rapporto);

    area.collegaModiCreazione(scelta);
    assert.deepEqual([una.hidden, csv.hidden, rapporto.hidden], [false, true, true]);

    scelta.value = 'csv';
    await scelta.dispatch('change');
    assert.deepEqual([una.hidden, csv.hidden, rapporto.hidden], [true, false, false]);

    rapporto.replaceChildren();
    scelta.value = 'una';
    await scelta.dispatch('change');
    scelta.value = 'csv';
    await scelta.dispatch('change');
    assert.equal(rapporto.hidden, true, 'un report vuoto resta nascosto');
});

test('senza la vista Nuova OPT la scelta delle modalità non fa nulla', () => {
    assert.doesNotThrow(() => area.collegaModiCreazione(null));
});
