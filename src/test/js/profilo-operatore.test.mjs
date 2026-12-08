/**
 * Profilo dell'operatore: nome e cognome obbligatori, salvataggio con un PUT e nome aggiornato nel menu dell'account
 * senza ricaricare la pagina.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaProfiloOperatore, iniziali } from '../../main/resources/static/js/profilo-operatore.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';

function documento(t) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { activeElement: null, createElement: tag => new NodoFinto(tag), createTextNode: testo => String(testo) },
        configurable: true
    });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
}

/** Modulo del profilo e menu dell'account, come li scrive il server. */
function pagina(t, { nome = 'Maria', cognome = 'Rossi' } = {}) {
    documento(t);
    const modulo = new NodoFinto('form', { id: 'modulo-profilo-operatore' });
    const campi = {};
    for (const [chiave, valore] of Object.entries({ nome, cognome })) {
        const etichetta = new NodoFinto('label', { classe: 'campo' });
        const input = Object.assign(new NodoFinto('input'), { name: chiave, value: valore });
        input.closest = selettore => (selettore === 'label' ? etichetta : null);
        etichetta.append(input);
        modulo.append(etichetta);
        campi[chiave] = input;
    }
    const invio = new NodoFinto('button');
    invio.setAttribute('type', 'submit');
    const piede = new NodoFinto('div', { classe: 'form-submit' });
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    piede.append(invio, esito);
    modulo.append(piede);
    modulo.elements = { namedItem: chiave => campi[chiave] ?? null };

    const chi = new NodoFinto('strong');
    chi.textContent = `${nome} ${cognome}`;
    const cerchio = new NodoFinto('button', { classe: 'account-cerchio' });
    cerchio.setAttribute('aria-label', `Menu dell’account ${nome} ${cognome}`);
    const sigla = new NodoFinto('span');
    sigla.setAttribute('aria-hidden', 'true');
    sigla.textContent = iniziali(`${nome} ${cognome}`);
    cerchio.append(sigla);
    const testata = {
        '.menu-account-chi strong': [chi],
        '.testata-azioni > .account-cerchio': [cerchio],
        '.account-cerchio > span[aria-hidden="true"]': [sigla]
    };
    const doc = {
        getElementById: id => (id === 'modulo-profilo-operatore' ? modulo : null),
        querySelectorAll: selettore => testata[selettore] ?? []
    };
    return { doc, modulo, campi, invio, esito, chi, cerchio, sigla };
}

test('le iniziali prendono la prima lettera o cifra della prima e dell\'ultima parola', () => {
    assert.equal(iniziali('Maria Rosa De Luca'), 'ML');
    assert.equal(iniziali('  élodie  '), 'É');
    assert.equal(iniziali('(Anna) 2B'), 'A2');
    assert.equal(iniziali(' – '), '?');
});

test('senza nome o cognome il profilo non parte e i campi mancanti lo dicono', async t => {
    const p = pagina(t, { nome: '  ', cognome: '' });
    const chiamate = [];
    collegaProfiloOperatore(p.doc, { api: async (...argomenti) => { chiamate.push(argomenti); } });

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, []);
    assert.equal(p.campi.nome.getAttribute('aria-invalid'), 'true');
    assert.equal(p.campi.cognome.getAttribute('aria-invalid'), 'true');
    assert.equal(p.campi.nome.closest('label').textContent, 'Indica il tuo nome');
    assert.equal(p.campi.cognome.closest('label').textContent, 'Indica il tuo cognome');
    assert.equal(globalThis.document.activeElement, p.campi.nome);
});

test('il salvataggio manda nome e cognome ripuliti e aggiorna il menu dell\'account', async t => {
    const p = pagina(t);
    p.campi.nome.value = '  maria rosa ';
    p.campi.cognome.value = ' De Luca';
    const chiamate = [];
    collegaProfiloOperatore(p.doc, {
        api: async (url, opzioni) => {
            chiamate.push([url, opzioni]);
            assert.equal(p.invio.disabled, true, 'niente doppio invio durante il salvataggio');
            return { nome: 'Maria Rosa', cognome: 'De Luca' };
        }
    });

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [['/api/operatore/profilo', { method: 'PUT', body: { nome: 'maria rosa', cognome: 'De Luca' } }]]);
    assert.equal(p.campi.nome.value, 'Maria Rosa', 'il campo mostra il nome come lo ha salvato il server');
    assert.equal(p.chi.textContent, 'Maria Rosa De Luca');
    assert.equal(p.cerchio.getAttribute('aria-label'), 'Menu dell’account Maria Rosa De Luca');
    assert.equal(p.sigla.textContent, 'ML');
    assert.equal(p.esito.textContent, 'Profilo salvato.');
    assert.equal(p.invio.disabled, false);
});

test('gli errori del server sui campi vanno accanto ai campi, gli altri nell\'esito con il ritorno all\'accesso', async t => {
    const p = pagina(t);
    let risposta = async () => {
        throw new ErroreHttp(400, { messaggio: 'Controlla i campi evidenziati', campi: { cognome: 'Al massimo 80 caratteri' } });
    };
    collegaProfiloOperatore(p.doc, { api: (...argomenti) => risposta(...argomenti) });

    await p.modulo.dispatch('submit');

    assert.equal(p.campi.cognome.getAttribute('aria-invalid'), 'true');
    assert.equal(p.campi.cognome.closest('label').textContent, 'Al massimo 80 caratteri');
    assert.equal(p.esito.textContent, '');
    assert.equal(p.chi.textContent, 'Maria Rossi', 'il menu resta com\'era');
    assert.equal(p.invio.disabled, false);

    risposta = async () => { throw new ErroreHttp(401, {}); };
    await p.modulo.dispatch('submit');

    assert.equal(p.campi.cognome.hasAttribute('aria-invalid'), false, 'il nuovo invio toglie gli errori di prima');
    assert.equal(p.esito.classList.contains('picus-errore'), true);
    assert.match(p.esito.textContent, /^La sessione è terminata\. .*Accedi di nuovo$/);
});

test('durante il salvataggio nome e cognome non si modificano; dopo un errore restano quelli scritti', async t => {
    const p = pagina(t);
    p.campi.nome.value = 'Maria Rosa';
    const bloccati = [];
    let risposta = async () => { throw new ErroreHttp(503, { messaggio: 'Servizio non disponibile' }); };
    collegaProfiloOperatore(p.doc, {
        api: async (...argomenti) => {
            bloccati.push([p.campi.nome.readOnly, p.campi.cognome.readOnly, p.modulo.getAttribute('aria-busy')]);
            return risposta(...argomenti);
        }
    });

    await p.modulo.dispatch('submit');

    assert.deepEqual(bloccati, [[true, true, 'true']]);
    assert.deepEqual([p.campi.nome.readOnly, p.campi.cognome.readOnly, p.modulo.getAttribute('aria-busy')],
        [false, false, 'false']);
    assert.equal(p.campi.nome.value, 'Maria Rosa', 'si riprova con i dati scritti');
    assert.equal(p.esito.textContent, 'Servizio non disponibile');

    risposta = async () => ({ nome: 'Maria Rosa', cognome: 'Rossi' });
    await p.modulo.dispatch('submit');

    assert.equal(p.esito.textContent, 'Profilo salvato.');
    assert.deepEqual([p.campi.nome.readOnly, p.campi.cognome.readOnly], [false, false]);
});
