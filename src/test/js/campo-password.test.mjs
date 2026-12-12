import test from 'node:test';
import assert from 'node:assert/strict';

import {
    collegaConferma, collegaOcchi, collegaOcchio, collegaRobustezza, valutaPassword
} from '../../main/resources/static/js/campo-password.js';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobale } from './supporto/ambiente.mjs';

// Campi password di accesso e attivazione: robustezza indicativa, occhio e verifica della conferma, sul DOM finto
// condiviso.

const ICONE = '/img/icons.svg#';

/** Campo password con l'id indicato, dentro il modulo se c'è. */
function campo(id = null, modulo = null) {
    const nodo = Object.assign(new NodoFinto('input', { id }), { type: 'password' });
    if (modulo) {
        modulo.append(nodo);
        nodo.form = modulo;
    }
    return nodo;
}

/** Come chi scrive nel campo. */
function scrivi(nodo, testo) {
    nodo.value = testo;
    nodo.dispatchEvent(new Event('input'));
}

const emetti = (nodo, tipo) => nodo.dispatchEvent(new Event(tipo));

/** Installa un documento finto che trova per id i campi indicati. */
function documento(t, ...campi) {
    const corpo = new NodoFinto('body');
    corpo.append(...campi.map(nodo => nodo.form ?? nodo));
    sostituisciGlobale(t, 'document', { getElementById: id => corpo.querySelector('#' + id) });
}

/** Pulsante a occhio con la sua icona, collegato al campo indicato. */
function occhio(controllato) {
    const pulsante = new NodoFinto('button');
    pulsante.setAttribute('data-occhio', '');
    pulsante.setAttribute('aria-controls', controllato);
    pulsante.icona = new NodoFinto('use');
    pulsante.append(pulsante.icona);
    return pulsante;
}

/** Nodo con l'attributo indicato, come i segnaposto del markup. */
function conAttributo(tag, attributo) {
    const nodo = new NodoFinto(tag);
    nodo.setAttribute(attributo, '');
    return nodo;
}

test('valutaPassword: vuota, corta, troppo lunga o con pochi caratteri diversi resta debole', () => {
    assert.deepEqual(valutaPassword(''), { livello: 0, etichetta: '', nota: 'almeno 12 caratteri' });
    assert.deepEqual(valutaPassword('estate2026'), { livello: 1, etichetta: 'debole', nota: '10 di 12 caratteri' });
    assert.deepEqual(valutaPassword('aaaaaaaaaaaa'),
        { livello: 1, etichetta: 'debole', nota: 'pochi caratteri diversi' });
    assert.deepEqual(valutaPassword('Abcdefghij1-'.repeat(6) + 'x'),
        { livello: 1, etichetta: 'troppo lunga', nota: 'al massimo 72 byte' });
});

test('valutaPassword conta i caratteri come il server, non le unità UTF-16, e i byte in UTF-8', () => {
    assert.equal(valutaPassword('😀'.repeat(11)).nota, '11 di 12 caratteri', 'ogni emoji è un carattere');
    // 36 lettere accentate sono 72 byte: il limite è compreso
    assert.equal(valutaPassword('àèìòùé'.repeat(6)).etichetta, 'buona');
    assert.equal(valutaPassword('àèìòùé'.repeat(6) + 'a').etichetta, 'troppo lunga');
});

test('valutaPassword: tipi di carattere e lunghezza alzano il livello fino a ottima', () => {
    assert.equal(valutaPassword('abcdefghijkl').etichetta, 'sufficiente');
    assert.equal(valutaPassword('Abcdefgh1234').etichetta, 'buona');
    assert.equal(valutaPassword('girasole-tram-pioggia').etichetta, 'buona', 'una frase lunga basta');
    assert.deepEqual(valutaPassword('Girasole-Tram-2026'), { livello: 4, etichetta: 'ottima', nota: 'almeno 12 caratteri' });
});

test('collegaOcchio: mostra e nasconde la password, con stato premuto e icona, e la maschera all’invio', t => {
    const password = campo('password', new NodoFinto('form'));
    documento(t, password);
    const pulsante = occhio('password');

    collegaOcchio(pulsante);
    assert.equal(pulsante.getAttribute('aria-pressed'), 'false');
    assert.equal(pulsante.icona.getAttribute('href'), ICONE + 'eye');

    emetti(pulsante, 'click');
    assert.equal(password.type, 'text');
    assert.equal(pulsante.getAttribute('aria-pressed'), 'true');
    assert.equal(pulsante.icona.getAttribute('href'), ICONE + 'eye-off');

    emetti(password.form, 'submit');
    assert.equal(password.type, 'password', 'il browser non conserva la password tra i testi digitati');
    assert.equal(pulsante.getAttribute('aria-pressed'), 'false');
});

test('collegaOcchio: il modulo svuotato, come alla chiusura della finestra delle passkey, torna mascherato', t => {
    const password = campo('passkey-password', new NodoFinto('form'));
    documento(t, password);
    const pulsante = occhio('passkey-password');
    collegaOcchio(pulsante);

    emetti(pulsante, 'click');
    assert.equal(password.type, 'text');
    emetti(password.form, 'reset');
    assert.deepEqual([password.type, pulsante.getAttribute('aria-pressed'), pulsante.icona.getAttribute('href')],
        ['password', 'false', ICONE + 'eye']);
});

test('collegaOcchio senza campo collegato non fa nulla', t => {
    documento(t, campo('password'));
    const orfano = occhio('manca');

    collegaOcchio(orfano);

    assert.deepEqual(orfano.eventi, {});
    assert.equal(orfano.getAttribute('aria-pressed'), null);
});

test('collegaOcchi collega solo i pulsanti con data-occhio della radice', t => {
    const password = campo('password');
    documento(t, password);
    const pulsante = occhio('password');
    const altro = new NodoFinto('button');
    altro.setAttribute('aria-controls', 'password');
    const radice = new NodoFinto('section');
    radice.append(pulsante, altro);

    collegaOcchi(radice);

    assert.deepEqual(altro.eventi, {}, 'un pulsante senza data-occhio resta com’è');
    emetti(pulsante, 'click');
    assert.equal(password.type, 'text');
});

test('collegaRobustezza: livello, parola e nota seguono il campo; la parola si nasconde a campo vuoto', () => {
    const password = campo();
    const parola = conAttributo('strong', 'data-robustezza');
    const nota = conAttributo('span', 'data-robustezza-nota');
    const rigaParola = new NodoFinto('span');
    rigaParola.append(parola);
    const riquadro = new NodoFinto();
    riquadro.append(rigaParola, nota);

    const aggiorna = collegaRobustezza(password, riquadro);
    assert.equal(riquadro.dataset.livello, '0');
    assert.equal(rigaParola.hidden, true);
    assert.equal(nota.textContent, 'almeno 12 caratteri');

    scrivi(password, 'Girasole-Tram-2026');
    assert.equal(riquadro.dataset.livello, '4');
    assert.equal(parola.textContent, 'ottima');
    assert.equal(rigaParola.hidden, false);

    password.value = '';
    aggiorna();
    assert.equal(riquadro.dataset.livello, '0', 'aggiorna rilegge il campo svuotato senza un evento');
});

test('collegaConferma: nascosta finché la conferma è vuota, poi dice se coincidono e blocca l’invio se no', () => {
    const password = campo();
    const conferma = campo();
    const icona = new NodoFinto('use');
    const testo = conAttributo('span', 'data-verifica');
    const esito = new NodoFinto('p');
    esito.append(icona, testo);

    const aggiorna = collegaConferma(password, conferma, esito);
    scrivi(password, 'girasole-tram-pioggia');
    assert.equal(esito.hidden, true, 'chi non ha ancora scritto la conferma non vede errori');
    assert.equal(conferma.validationMessage, '');

    scrivi(conferma, 'girasole');
    assert.equal(esito.hidden, false);
    assert.equal(esito.dataset.esito, 'no');
    assert.equal(icona.getAttribute('href'), ICONE + 'close');
    assert.equal(testo.textContent, 'Le due password non coincidono');
    assert.equal(conferma.validationMessage, 'Le due password non coincidono.');
    assert.equal(conferma.getAttribute('aria-invalid'), 'true');
    assert.equal(aggiorna(), false);

    scrivi(password, 'girasole');
    assert.equal(esito.dataset.esito, 'ok', 'anche cambiare la prima password aggiorna la verifica');
    assert.equal(icona.getAttribute('href'), ICONE + 'check');
    assert.equal(testo.textContent, 'Le due password coincidono');
    assert.equal(conferma.validationMessage, '');
    assert.equal(conferma.hasAttribute('aria-invalid'), false);
    assert.equal(aggiorna(), true);
});
