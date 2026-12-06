import test from 'node:test';
import assert from 'node:assert/strict';

// Pagina /login dopo il recupero della password (#281): il server mostra la conferma del cambio e lo script le dà
// il fuoco, così chi usa un lettore di schermo la sente subito. Il DOM è finto e scritto a mano.

class Elemento {
    constructor(proprieta = {}) {
        this.textContent = '';
        this.disabled = false;
        this.ascoltatori = {};
        this.messoAFuoco = 0;
        Object.assign(this, proprieta);
    }

    addEventListener(evento, azione) { this.ascoltatori[evento] = azione; }
    getAttribute(nome) { return nome === 'action' ? '/login' : null; }
    focus() { this.messoAFuoco++; }
}

let caricamenti = 0;

/** Installa il DOM finto della pagina di accesso e avvia lo script con una copia nuova del modulo. */
async function avviaPaginaLogin(t, { conConferma }) {
    const elementi = {
        formLogin: new Elemento(),
        email: new Elemento({ value: '' }),
        password: new Elemento({ value: '' }),
        btnLogin: new Elemento({ textContent: 'Accedi' })
    };
    if (conConferma) elementi['esito-recupero'] = new Elemento({ textContent: 'Password cambiata.' });
    for (const [nome, valore] of Object.entries({
        document: { getElementById: id => elementi[id] ?? null, querySelectorAll: () => [] },
        location: { hash: '' },
        window: new EventTarget()
    })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]);
    }
    const { avviaLogin } = await import(`../../main/resources/static/js/login.js?pagina=${++caricamenti}`);
    avviaLogin();
    return elementi;
}

test('dopo il cambio password la conferma del recupero riceve il fuoco una volta', async t => {
    const pagina = await avviaPaginaLogin(t, { conConferma: true });

    assert.equal(pagina['esito-recupero'].messoAFuoco, 1);
    assert.equal(pagina.email.messoAFuoco, 0);
    assert.equal(pagina.password.messoAFuoco, 0);
});

test('senza conferma del recupero la pagina di accesso si avvia senza spostare il fuoco', async t => {
    const pagina = await avviaPaginaLogin(t, { conConferma: false });

    assert.equal(pagina.email.messoAFuoco, 0);
    assert.equal(pagina.password.messoAFuoco, 0);
    assert.equal(pagina.btnLogin.disabled, false);
});
