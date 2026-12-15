import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';

// Pagina /login dopo il recupero della password (#281): il server mostra la conferma del cambio e lo script le dà
// il fuoco, così chi usa un lettore di schermo la sente subito. Il DOM è quello finto condiviso.

let caricamenti = 0;

/** Nodo con l'id e il testo indicati; il fuoco ricevuto si conta con focus.mock.callCount(). */
function nodo(t, tag, id, testo = '') {
    const elemento = new NodoFinto(tag, { id });
    elemento.textContent = testo;
    t.mock.method(elemento, 'focus');
    return elemento;
}

/** Installa il DOM finto della pagina di accesso e avvia lo script con una copia nuova del modulo. */
async function avviaPaginaLogin(t, { conConferma, altriElementi = [], altriGlobali = {} }) {
    const elementi = {
        formLogin: nodo(t, 'form', 'formLogin'),
        email: nodo(t, 'input', 'email'),
        password: nodo(t, 'input', 'password'),
        btnLogin: nodo(t, 'button', 'btnLogin', 'Accedi')
    };
    elementi.formLogin.setAttribute('action', '/login');
    elementi.formLogin.append(elementi.email, elementi.password, elementi.btnLogin);
    for (const altro of altriElementi) elementi[altro.id] = altro;
    if (conConferma) elementi['esito-recupero'] = nodo(t, 'p', 'esito-recupero', 'Password cambiata.');
    const corpo = new NodoFinto('body');
    corpo.append(...Object.values(elementi).filter(elemento => !elemento.parentElement));
    sostituisciGlobali(t, {
        document: {
            createElement: tag => new NodoFinto(tag),
            getElementById: id => corpo.querySelector('#' + id),
            querySelectorAll: selettore => corpo.querySelectorAll(selettore)
        },
        location: { hash: '' },
        window: new EventTarget(),
        ...altriGlobali
    });
    const { avviaLogin } = await import(`../../main/resources/static/js/login.js?pagina=${++caricamenti}`);
    avviaLogin();
    return elementi;
}

const ORIGINE = 'https://picus.test';
const byte = (...valori) => Uint8Array.from(valori).buffer;

/** Pagina di accesso con la passkey disponibile: il browser firma e il server risponde come indicato. */
async function accediConPasskey(t, { hash = '', rispostaAccesso }) {
    const aperte = [];
    const pagina = await avviaPaginaLogin(t, {
        conConferma: false,
        altriElementi: [nodo(t, 'button', 'btnPasskey'), nodo(t, 'p', 'esito-passkey')],
        altriGlobali: {
            location: { hash, origin: ORIGINE, assign: url => aperte.push(url) },
            PublicKeyCredential: function PublicKeyCredential() {},
            navigator: { credentials: { get: async () => ({ id: 'c', rawId: byte(1), type: 'public-key',
                response: { authenticatorData: byte(4), clientDataJSON: byte(3), signature: byte(5), userHandle: null } }) } },
            fetch: async url => {
                if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
                if (url === '/api/auth/passkey/opzioni') return Response.json({ publicKey: { challenge: 'AQ' } });
                if (url === '/api/auth/passkey/accesso') return rispostaAccesso();
                return new Response(null, { status: 404 });
            }
        }
    });
    await pagina.btnPasskey.dispatch('click');
    return aperte;
}

test('dopo il cambio password la conferma del recupero riceve il fuoco una volta', async t => {
    const pagina = await avviaPaginaLogin(t, { conConferma: true });

    assert.equal(pagina['esito-recupero'].focus.mock.callCount(), 1);
    assert.equal(pagina.email.focus.mock.callCount(), 0, 'l’email non ruba il fuoco alla conferma');
    assert.equal(pagina.password.focus.mock.callCount(), 0, 'la password non ruba il fuoco alla conferma');
});

test('senza conferma del recupero la pagina di accesso si avvia senza spostare il fuoco', async t => {
    const pagina = await avviaPaginaLogin(t, { conConferma: false });

    assert.equal(pagina.email.focus.mock.callCount(), 0, 'il fuoco resta dove lo mette il browser');
    assert.equal(pagina.password.focus.mock.callCount(), 0, 'il fuoco resta dove lo mette il browser');
    assert.equal(pagina.btnLogin.disabled, false);
});

test('dopo la passkey si riapre la pagina del link da cui era partito l’accesso', async t => {
    const aperte = await accediConPasskey(t, {
        rispostaAccesso: () => Response.json({ destinazione: '/comunicazioni/42?da=email' })
    });

    assert.deepEqual(aperte, [`${ORIGINE}/comunicazioni/42?da=email`]);
});

test('senza una pagina da riprendere la passkey apre la dashboard con la sezione del link', async t => {
    const aperte = await accediConPasskey(t, { hash: '#comunicazioni', rispostaAccesso: () => new Response(null, { status: 204 }) });

    assert.deepEqual(aperte, [`${ORIGINE}/#comunicazioni`]);
});

test('la pagina da riprendere resta su PICUS: un altro indirizzo o uno illeggibile porta alla dashboard', async () => {
    const { paginaDopoAccesso } = await import('../../main/resources/static/js/login.js');

    assert.equal(paginaDopoAccesso('/comunicazioni/42', '', ORIGINE), `${ORIGINE}/comunicazioni/42`);
    assert.equal(paginaDopoAccesso('/opt/dashboard?vista=archivio', '#avvisi', ORIGINE), `${ORIGINE}/opt/dashboard?vista=archivio#avvisi`);
    for (const altrove of ['//altro.example/x', '/\\altro.example/x', 'https://altro.example/x', 'comunicazioni/42', '//[', null, 42]) {
        assert.equal(paginaDopoAccesso(altrove, '', ORIGINE), `${ORIGINE}/`, String(altrove));
    }
});

test('un percorso che normalizzato comincia con due barre apre comunque una pagina di PICUS', async () => {
    const { paginaDopoAccesso } = await import('../../main/resources/static/js/login.js');

    for (const percorso of ['/.//altro.example/x', '/a/..//altro.example/x']) {
        // Il browser risolve rispetto alla pagina di accesso quello che riceve location.assign.
        const aperta = new URL(paginaDopoAccesso(percorso, '#comunicazioni', ORIGINE), `${ORIGINE}/login`);
        assert.equal(aperta.origin, ORIGINE, percorso);
        assert.equal(aperta.hash, '#comunicazioni', percorso);
    }
});

test('all’invio il pulsante Accedi mostra l’attesa e un secondo invio non parte', async t => {
    const pagina = await avviaPaginaLogin(t, { conConferma: false });
    let bloccati = 0;

    await pagina.formLogin.dispatch('submit', { preventDefault: () => { bloccati += 1; } });
    assert.equal(pagina.btnLogin.getAttribute('aria-busy'), 'true');
    assert.ok(pagina.btnLogin.querySelector('.puntini'), 'i tre puntini sono nel pulsante');
    assert.equal(pagina.btnLogin.textContent, 'Accedi', 'il testo resta per i lettori di schermo');
    assert.equal(bloccati, 0, 'il primo invio parte');

    await pagina.formLogin.dispatch('submit', { preventDefault: () => { bloccati += 1; } });
    assert.equal(bloccati, 1, 'il secondo invio si ferma');
});

test('tornando alla pagina con Indietro il pulsante Accedi esce dall’attesa', async t => {
    const pagina = await avviaPaginaLogin(t, { conConferma: false });
    await pagina.formLogin.dispatch('submit', {});

    globalThis.window.dispatchEvent(new Event('pageshow'));

    assert.equal(pagina.btnLogin.getAttribute('aria-busy'), null);
    assert.equal(pagina.btnLogin.querySelector('.puntini'), null);
});
