// Collaudo della #312 per la User Story #256: il campo «Persone a cui serve la misura» nel modulo della nuova
// richiesta. Pagina simulata con gli stessi id del modello Thymeleaf; il server è un fetch finto che registra i corpi.
// Il lato server (salvataggio, rifiuti e consultazione) è in ConteggioPersoneNucleoIntegrazioneTest.
import test, { describe } from 'node:test';
import assert from 'node:assert/strict';

const ERRORE_NUCLEO = 'Indica un numero intero di persone, almeno 1';
const ERRORE_PERSONA = 'Il numero di persone si indica solo per un nucleo familiare';
const originali = Object.fromEntries(['document', 'sessionStorage', 'fetch']
    .map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
globalThis.CSS ??= { escape: valore => valore };

function elemento(proprieta = {}) {
    return {
        hidden: false, disabled: false, textContent: '', value: '', dataset: {}, eventi: {}, attributi: new Map(),
        addEventListener(nome, azione) { this.eventi[nome] = azione; },
        setAttribute(nome, valore) { this.attributi.set(nome, String(valore)); },
        removeAttribute(nome) { this.attributi.delete(nome); },
        querySelectorAll() { return []; }, querySelector() { return null; },
        append() {}, remove() {},
        focus() { globalThis.document.activeElement = this; },
        ...proprieta
    };
}

/** Modulo appena aperto: «Persona» selezionata e campo del conteggio nascosto e disattivato, come nel modello. */
async function modulo(t, server) {
    const nodi = new Map();
    const nodo = id => {
        if (!nodi.has(id)) nodi.set(id, elemento({ hidden: true }));
        return nodi.get(id);
    };
    const persone = elemento({ disabled: true, validity: { badInput: false } });
    nodo('campo-persone-nucleo').hidden = true;
    const form = nodo('richiestaForm');
    form.hidden = false;
    form.dataset = { utente: 'opt-collaudo', csrfHeader: 'X-CSRF-TOKEN', csrfParametro: '_csrf' };
    const campo = value => ({ value, selectedOptions: [{ textContent: String(value) }], focus() {} });
    form.elements = {
        misuraId: campo('7'), tipoDestinatario: campo('PERSONA'), comuneCodice: campo('napoli'),
        description: { value: '', disabled: false }
    };
    form.elements.namedItem = nome => nome === '_csrf' ? { value: 'csrf' } : nome === 'personeNucleo' ? persone : null;
    form.querySelector = selettore => selettore === '[name="personeNucleo"]' ? persone
        : selettore === '[aria-invalid]' && persone.attributi.has('aria-invalid') ? persone : null;
    form.querySelectorAll = selettore => selettore === '[aria-invalid]' && persone.attributi.has('aria-invalid')
        ? [persone] : selettore === '.picus-errore' ? [nodo('errore-personeNucleo'), nodo('errore-invio')] : [];
    form.reset = () => {
        form.elements.tipoDestinatario.value = 'PERSONA';
        persone.value = '';
    };
    const corpi = [];
    const fetch = async (url, opzioni = {}) => {
        if (url.endsWith('/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        corpi.push(JSON.parse(opzioni.body));
        return server(JSON.parse(opzioni.body));
    };
    const memoria = new Map();
    const sessionStorage = {
        getItem: k => memoria.get(k) ?? null, setItem: (k, v) => memoria.set(k, v), removeItem: k => memoria.delete(k)
    };
    const document = {
        getElementById: id => id === 'errore-richiesta' ? null : nodo(id), activeElement: null, createElement: () => elemento()
    };
    for (const [nome, value] of Object.entries({ document, sessionStorage, fetch })) {
        Object.defineProperty(globalThis, nome, { value, configurable: true, writable: true });
        t.after(() => originali[nome] ? Object.defineProperty(globalThis, nome, originali[nome]) : delete globalThis[nome]);
    }
    const { avviaNuovaRichiesta } = await import('../../main/resources/static/js/nuova-richiesta.js?collaudo=' + crypto.randomUUID());
    avviaNuovaRichiesta();
    const scegli = async tipo => {
        form.elements.tipoDestinatario.value = tipo;
        await form.eventi.change({ target: { name: 'tipoDestinatario' } });
    };
    const invia = () => form.eventi.submit({ preventDefault() {} });
    return { nodo, form, persone, corpi, memoria, scegli, invia, campo: nodo('campo-persone-nucleo') };
}

const creata = () => Response.json({ id: '00000000-0000-0000-0000-000000000312' }, { status: 201 });
const rifiuto = (messaggio, campi) => Response.json({ codice: 'BAD_REQUEST', messaggio, campi }, { status: 400 });

describe('Criterio 1: il campo compare solo selezionando «Nucleo familiare»', () => {
    test('all’apertura (Persona) il campo è nascosto e disattivato; con Nucleo compare ed è compilabile', async t => {
        const m = await modulo(t, creata);
        assert.equal(m.campo.hidden, true);
        assert.equal(m.persone.disabled, true);

        await m.scegli('NUCLEO');
        assert.equal(m.campo.hidden, false);
        assert.equal(m.persone.disabled, false);
    });

    test('un cambio di altri campi non apre il campo; l’azzeramento del modulo lo richiude', async t => {
        const m = await modulo(t, creata);
        await m.form.eventi.change({ target: { name: 'comuneCodice' } });
        assert.equal(m.campo.hidden, true);

        await m.scegli('NUCLEO');
        m.form.reset();
        m.form.eventi.reset();
        await new Promise(resolve => queueMicrotask(resolve));
        assert.equal(m.campo.hidden, true);
        assert.equal(m.persone.disabled, true);
    });
});

describe('Criterio 2: nucleo con il campo vuoto', () => {
    test('la richiesta parte senza la chiave personeNucleo e viene confermata', async t => {
        const m = await modulo(t, creata);
        await m.scegli('NUCLEO');
        await m.invia();
        assert.equal(m.corpi.length, 1);
        assert.equal(m.corpi[0].tipoDestinatario, 'NUCLEO');
        assert.equal('personeNucleo' in m.corpi[0], false);
        assert.equal(m.nodo('conferma').hidden, false);
        assert.equal(m.nodo('errore-personeNucleo').textContent, '');
    });
});

describe('Criterio 3: un intero da 1 in su viene inviato', () => {
    for (const valore of ['1', '3', '2147483647']) {
        test(`«${valore}» parte come numero JSON, non come testo`, async t => {
            const m = await modulo(t, creata);
            await m.scegli('NUCLEO');
            m.persone.value = valore;
            await m.invia();
            assert.equal(m.corpi.length, 1);
            assert.strictEqual(m.corpi[0].personeNucleo, Number(valore));
            assert.equal(m.nodo('conferma').hidden, false);
        });
    }

    test('il conteggio fa parte dell’impronta: dopo un invio incerto, cambiarlo chiede una verifica e non reinvia', async t => {
        const m = await modulo(t, async () => Response.json({ codice: 'SERVICE_UNAVAILABLE', messaggio: 'Non disponibile', campi: {} }, { status: 503 }));
        await m.scegli('NUCLEO');
        m.persone.value = '3';
        await m.invia();
        assert.equal(m.corpi.length, 1);
        assert.equal(m.nodo('invio-incerto').hidden, false);

        // Il modulo resta bloccato sull'invio da verificare; si simula una pagina riaperta con un conteggio diverso.
        const salvato = [...m.memoria.values()][0];
        const t2 = await modulo(t, creata);
        t2.memoria.set('picus:invio-pendente:opt-collaudo', salvato);
        await t2.scegli('NUCLEO');
        t2.persone.value = '4';
        await t2.invia();
        assert.equal(t2.corpi.length, 0, 'nessun nuovo invio con dati diversi');
        assert.match(t2.nodo('errore-invio').textContent, /invio da verificare/);
    });
});

describe('Criterio 4: valori non interi, zero o negativi', () => {
    for (const valore of ['0', '-1', '-37', '4.75', '1.5', '2147483648']) {
        test(`«${valore}» non parte: errore sul campo con il testo del server, campo marcato e in primo piano`, async t => {
            const m = await modulo(t, creata);
            await m.scegli('NUCLEO');
            m.persone.value = valore;
            await m.invia();
            assert.deepEqual(m.corpi, []);
            assert.equal(m.nodo('errore-personeNucleo').textContent, ERRORE_NUCLEO);
            assert.equal(m.persone.attributi.get('aria-invalid'), 'true');
            assert.equal(globalThis.document.activeElement, m.persone);
            assert.equal(m.nodo('conferma').hidden, true);
        });
    }

    test('un testo non numerico (badInput del browser) non parte e mostra lo stesso errore', async t => {
        const m = await modulo(t, creata);
        await m.scegli('NUCLEO');
        m.persone.validity.badInput = true;
        await m.invia();
        assert.deepEqual(m.corpi, []);
        assert.equal(m.nodo('errore-personeNucleo').textContent, ERRORE_NUCLEO);
    });

    test('la validazione del browser (evento invalid) mostra il testo del server accanto al campo', async t => {
        const m = await modulo(t, creata);
        await m.scegli('NUCLEO');
        m.persone.value = '0';
        m.persone.eventi.invalid();
        assert.equal(m.nodo('errore-personeNucleo').textContent, ERRORE_NUCLEO);
        assert.equal(m.persone.attributi.get('aria-invalid'), 'true');
    });

    test('correggendo il valore l’errore sparisce e la richiesta parte con il numero corretto', async t => {
        const m = await modulo(t, creata);
        await m.scegli('NUCLEO');
        m.persone.value = '-2';
        await m.invia();
        m.persone.value = '2';
        m.persone.eventi.input();
        assert.equal(m.nodo('errore-personeNucleo').textContent, '');
        assert.equal(m.persone.attributi.has('aria-invalid'), false);
        await m.invia();
        assert.equal(m.corpi.length, 1);
        assert.strictEqual(m.corpi[0].personeNucleo, 2);
    });

    test('il rifiuto del server compare sul campo; il modulo resta compilato e modificabile', async t => {
        const m = await modulo(t, async () => rifiuto('Formato dei dati non valido', { personeNucleo: ERRORE_NUCLEO }));
        await m.scegli('NUCLEO');
        m.persone.value = '3';
        await m.invia();
        assert.equal(m.corpi.length, 1);
        assert.equal(m.nodo('errore-personeNucleo').textContent, ERRORE_NUCLEO);
        assert.equal(m.persone.attributi.get('aria-invalid'), 'true');
        assert.equal(m.nodo('errore-invio').textContent, 'Formato dei dati non valido');
        assert.equal(m.nodo('campi-invio').disabled, false);
        assert.equal(m.nodo('invio-incerto').hidden, true, 'un 400 certifica che la richiesta non esiste');
        assert.equal(m.persone.value, '3');
    });
});

describe('Criterio 5: passando a «Persona» il valore non viene inviato', () => {
    test('valore inserito per il nucleo, poi Persona: campo nascosto e disattivato, chiave assente nel corpo', async t => {
        const m = await modulo(t, creata);
        await m.scegli('NUCLEO');
        m.persone.value = '5';
        await m.scegli('PERSONA');
        assert.equal(m.campo.hidden, true);
        assert.equal(m.persone.disabled, true);
        await m.invia();
        assert.equal(m.corpi.length, 1);
        assert.equal(m.corpi[0].tipoDestinatario, 'PERSONA');
        assert.equal('personeNucleo' in m.corpi[0], false);
    });

    test('un valore non valido lasciato nel campo non blocca l’invio per una persona', async t => {
        const m = await modulo(t, creata);
        await m.scegli('NUCLEO');
        m.persone.value = '0';
        await m.scegli('PERSONA');
        await m.invia();
        assert.equal(m.corpi.length, 1);
        assert.equal('personeNucleo' in m.corpi[0], false);
        assert.equal(m.nodo('errore-personeNucleo').textContent, '');
    });

    test('il rifiuto del server per una persona con conteggio si legge sul campo', async t => {
        const m = await modulo(t, async () => rifiuto('Controlla i campi della richiesta', { personeNucleo: ERRORE_PERSONA }));
        await m.invia();
        assert.equal(m.nodo('errore-personeNucleo').textContent, ERRORE_PERSONA);
        assert.equal(m.nodo('errore-invio').textContent, 'Controlla i campi della richiesta');
    });
});
