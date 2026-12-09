import test from 'node:test';
import assert from 'node:assert/strict';

import {
    collegaConferma, collegaOcchi, collegaOcchio, collegaRobustezza, valutaPassword
} from '../../main/resources/static/js/campo-password.js';

// Campi password di accesso e attivazione: robustezza indicativa, occhio e verifica della conferma. Il DOM è finto e
// scritto a mano.

class Elemento {
    constructor(proprieta = {}) {
        this.textContent = '';
        this.hidden = false;
        this.dataset = {};
        this.attributi = {};
        this.ascoltatori = {};
        Object.assign(this, proprieta);
    }

    setAttribute(nome, valore) { this.attributi[nome] = String(valore); }
    getAttribute(nome) { return this.attributi[nome] ?? null; }
    removeAttribute(nome) { delete this.attributi[nome]; }
    hasAttribute(nome) { return nome in this.attributi; }
    addEventListener(evento, azione) { (this.ascoltatori[evento] ??= []).push(azione); }
    querySelector() { return null; }
    emetti(evento) { for (const azione of this.ascoltatori[evento] ?? []) azione(); }
}

class Campo extends Elemento {
    constructor(proprieta = {}) {
        super({ value: '', type: 'password', validita: '', ...proprieta });
    }

    setCustomValidity(messaggio) { this.validita = messaggio; }

    scrivi(testo) {
        this.value = testo;
        this.emetti('input');
    }
}

/** Installa un documento finto che trova gli elementi per id. */
function documento(t, elementi) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { getElementById: id => elementi[id] ?? null }, configurable: true
    });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document);
}

function occhio(controllato) {
    const icona = new Elemento();
    const pulsante = new Elemento({ icona, querySelector: selettore => selettore === 'use' ? icona : null });
    pulsante.setAttribute('aria-controls', controllato);
    return pulsante;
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
    const modulo = new Elemento();
    const campo = new Campo({ form: modulo });
    documento(t, { password: campo });
    const pulsante = occhio('password');

    collegaOcchio(pulsante);
    assert.equal(pulsante.getAttribute('aria-pressed'), 'false');
    assert.equal(pulsante.icona.getAttribute('href'), '/img/icons.svg#eye');

    pulsante.emetti('click');
    assert.equal(campo.type, 'text');
    assert.equal(pulsante.getAttribute('aria-pressed'), 'true');
    assert.equal(pulsante.icona.getAttribute('href'), '/img/icons.svg#eye-off');

    modulo.emetti('submit');
    assert.equal(campo.type, 'password', 'il browser non conserva la password tra i testi digitati');
    assert.equal(pulsante.getAttribute('aria-pressed'), 'false');
});

test('collegaOcchio: il modulo svuotato, come alla chiusura della finestra delle passkey, torna mascherato', t => {
    const modulo = new Elemento();
    const campo = new Campo({ form: modulo });
    documento(t, { 'passkey-password': campo });
    const pulsante = occhio('passkey-password');
    collegaOcchio(pulsante);

    pulsante.emetti('click');
    assert.equal(campo.type, 'text');
    modulo.emetti('reset');
    assert.deepEqual([campo.type, pulsante.getAttribute('aria-pressed'), pulsante.icona.getAttribute('href')],
        ['password', 'false', '/img/icons.svg#eye']);
});

test('collegaOcchio senza campo collegato non fa nulla; collegaOcchi collega ogni occhio della radice', t => {
    const campo = new Campo();
    documento(t, { password: campo });
    const orfano = occhio('manca');
    collegaOcchio(orfano);
    assert.deepEqual(orfano.ascoltatori, {});

    const pulsante = occhio('password');
    let selettoreUsato;
    collegaOcchi({ querySelectorAll: selettore => { selettoreUsato = selettore; return [pulsante]; } });
    assert.equal(selettoreUsato, 'button[data-occhio]');
    pulsante.emetti('click');
    assert.equal(campo.type, 'text');
});

test('collegaRobustezza: livello, parola e nota seguono il campo; la parola si nasconde a campo vuoto', () => {
    const campo = new Campo();
    const parola = new Elemento({ parentElement: new Elemento() });
    const nota = new Elemento();
    const riquadro = new Elemento({
        querySelector: selettore => selettore === '[data-robustezza]' ? parola : nota
    });

    const aggiorna = collegaRobustezza(campo, riquadro);
    assert.equal(riquadro.dataset.livello, '0');
    assert.equal(parola.parentElement.hidden, true);
    assert.equal(nota.textContent, 'almeno 12 caratteri');

    campo.scrivi('Girasole-Tram-2026');
    assert.equal(riquadro.dataset.livello, '4');
    assert.equal(parola.textContent, 'ottima');
    assert.equal(parola.parentElement.hidden, false);

    campo.value = '';
    aggiorna();
    assert.equal(riquadro.dataset.livello, '0');
});

test('collegaConferma: nascosta finché la conferma è vuota, poi dice se coincidono e blocca l’invio se no', () => {
    const password = new Campo();
    const conferma = new Campo();
    const icona = new Elemento();
    const testo = new Elemento();
    const esito = new Elemento({
        querySelector: selettore => selettore === 'use' ? icona : selettore === '[data-verifica]' ? testo : null
    });

    const aggiorna = collegaConferma(password, conferma, esito);
    password.scrivi('girasole-tram-pioggia');
    assert.equal(esito.hidden, true, 'chi non ha ancora scritto la conferma non vede errori');
    assert.equal(conferma.validita, '');

    conferma.scrivi('girasole');
    assert.equal(esito.hidden, false);
    assert.equal(esito.dataset.esito, 'no');
    assert.equal(icona.getAttribute('href'), '/img/icons.svg#close');
    assert.equal(testo.textContent, 'Le due password non coincidono');
    assert.equal(conferma.validita, 'Le due password non coincidono.');
    assert.equal(conferma.getAttribute('aria-invalid'), 'true');
    assert.equal(aggiorna(), false);

    password.scrivi('girasole');
    assert.equal(esito.dataset.esito, 'ok', 'anche cambiare la prima password aggiorna la verifica');
    assert.equal(icona.getAttribute('href'), '/img/icons.svg#check');
    assert.equal(testo.textContent, 'Le due password coincidono');
    assert.equal(conferma.validita, '');
    assert.equal(conferma.hasAttribute('aria-invalid'), false);
    assert.equal(aggiorna(), true);
});
