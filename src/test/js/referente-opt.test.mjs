/**
 * Scheda Referente del profilo OPT: campi obbligatori controllati prima dell'invio, salvataggio con i valori ripuliti
 * dal server, errori del server sui campi ed errori generali nell'esito.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaReferenteOpt } from '../../main/resources/static/js/referente-opt.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';

function campo(nome, valore = '') {
    const etichetta = new NodoFinto('label', { classe: 'campo' });
    const input = Object.assign(new NodoFinto('input'), { name: nome, value: valore });
    etichetta.append(input);
    return { etichetta, input };
}

/** Pagina con il modulo come lo scrive il server; document serve agli errori e al focus. */
function pagina(t, { nome = '', cognome = '' } = {}) {
    const modulo = new NodoFinto('form', { id: 'modulo-referente-opt' });
    const campi = { nome: campo('nome', nome), cognome: campo('cognome', cognome) };
    const invio = Object.assign(new NodoFinto('button'), { type: 'submit' });
    invio.setAttribute('type', 'submit');
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    modulo.append(campi.nome.etichetta, campi.cognome.etichetta, invio, esito);
    modulo.elements = { namedItem: n => campi[n]?.input ?? null };
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { activeElement: null, createElement: tag => new NodoFinto(tag),
            createTextNode: testo => String(testo) }, configurable: true
    });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
    const doc = { getElementById: id => (id === 'modulo-referente-opt' ? modulo : null) };
    return { doc, modulo, invio, esito, nome: campi.nome.input, cognome: campi.cognome.input };
}

const errori = nodo => nodo.querySelectorAll('.picus-errore').map(e => e.textContent);

test('campi vuoti: nessuna richiesta, un errore per campo e il focus sul primo', async t => {
    const p = pagina(t, { nome: '  ' });
    const chiamate = [];
    collegaReferenteOpt(p.doc, { api: async (...args) => chiamate.push(args) });

    await p.modulo.dispatch('submit');

    assert.equal(chiamate.length, 0);
    assert.deepEqual(errori(p.modulo), ['Indica il nome del referente', 'Indica il cognome del referente']);
    assert.equal(p.nome.getAttribute('aria-invalid'), 'true');
    assert.equal(document.activeElement, p.nome);
});

test('salvataggio: invia i valori senza spazi ai lati e mostra quelli ripuliti dal server', async t => {
    const p = pagina(t, { nome: ' Maria  Grazia ', cognome: 'Rossi ' });
    const chiamate = [];
    collegaReferenteOpt(p.doc, {
        api: async (url, opzioni) => {
            chiamate.push([url, opzioni]);
            assert.equal(p.invio.disabled, true, 'niente doppio invio durante il salvataggio');
            return { nome: 'Maria Grazia', cognome: 'Rossi' };
        }
    });

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [['/api/opt/profilo/referente',
        { method: 'PUT', body: { nome: 'Maria  Grazia', cognome: 'Rossi' } }]]);
    assert.equal(p.nome.value, 'Maria Grazia');
    assert.match(p.esito.textContent, /Referente salvato/);
    assert.equal(p.esito.classList.contains('picus-errore'), false);
    assert.equal(p.invio.disabled, false);
});

test('errori del server sui campi: compaiono accanto ai campi, non nell’esito', async t => {
    const p = pagina(t, { nome: 'Mario1', cognome: 'Rossi' });
    collegaReferenteOpt(p.doc, {
        api: async () => {
            throw new ErroreHttp(400, { messaggio: 'Controlla nome e cognome del referente',
                campi: { nome: 'Usa solo lettere, spazi, apostrofi, punti e trattini' } });
        }
    });

    await p.modulo.dispatch('submit');

    assert.deepEqual(errori(p.modulo), ['Usa solo lettere, spazi, apostrofi, punti e trattini']);
    assert.equal(p.esito.textContent, '');
    assert.equal(p.invio.disabled, false);
});

test('sessione scaduta: errore generale con il collegamento per accedere di nuovo', async t => {
    const p = pagina(t, { nome: 'Maria', cognome: 'Rossi' });
    collegaReferenteOpt(p.doc, { api: async () => { throw new ErroreHttp(401, null); } });

    await p.modulo.dispatch('submit');

    assert.equal(p.esito.classList.contains('picus-errore'), true);
    assert.match(p.esito.textContent, /Accedi di nuovo/);
});

test('senza il modulo nella pagina non succede nulla', () => {
    assert.doesNotThrow(() => collegaReferenteOpt({ getElementById: () => null }));
});
