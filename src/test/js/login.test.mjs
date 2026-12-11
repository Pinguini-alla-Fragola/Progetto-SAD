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
async function avviaPaginaLogin(t, { conConferma, altriElementi = {}, altriGlobali = {} }) {
    const elementi = {
        formLogin: new Elemento(),
        email: new Elemento({ value: '' }),
        password: new Elemento({ value: '' }),
        btnLogin: new Elemento({ textContent: 'Accedi' }),
        ...altriElementi
    };
    if (conConferma) elementi['esito-recupero'] = new Elemento({ textContent: 'Password cambiata.' });
    for (const [nome, valore] of Object.entries({
        document: { getElementById: id => elementi[id] ?? null, querySelectorAll: () => [] },
        location: { hash: '' },
        window: new EventTarget(),
        ...altriGlobali
    })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]);
    }
    const { avviaLogin } = await import(`../../main/resources/static/js/login.js?pagina=${++caricamenti}`);
    avviaLogin();
    return elementi;
}

const ORIGINE = 'https://picus.test';
const byte = (...valori) => Uint8Array.from(valori).buffer;

/** Pagina di accesso con la passkey disponibile: il browser firma e il server risponde come indicato. */
async function accediConPasskey(t, { hash = '', rispostaAccesso, restaConnesso, corpi = [] }) {
    const aperte = [];
    const pagina = await avviaPaginaLogin(t, {
        conConferma: false,
        altriElementi: {
            btnPasskey: new Elemento(),
            'esito-passkey': new Elemento({ classList: { toggle() {} } }),
            ...(restaConnesso === undefined ? {} : { restaConnesso: new Elemento({ checked: restaConnesso }) })
        },
        altriGlobali: {
            location: { hash, origin: ORIGINE, assign: url => aperte.push(url) },
            PublicKeyCredential: function PublicKeyCredential() {},
            navigator: { credentials: { get: async () => ({ id: 'c', rawId: byte(1), type: 'public-key',
                response: { authenticatorData: byte(4), clientDataJSON: byte(3), signature: byte(5), userHandle: null } }) } },
            fetch: async (url, opzioni) => {
                if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
                if (url === '/api/auth/passkey/opzioni') return Response.json({ publicKey: { challenge: 'AQ' } });
                if (url === '/api/auth/passkey/accesso') {
                    corpi.push(JSON.parse(opzioni.body));
                    return rispostaAccesso();
                }
                return new Response(null, { status: 404 });
            }
        }
    });
    await pagina.btnPasskey.ascoltatori.click();
    return aperte;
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

test('«Resta connesso su questo dispositivo» spuntato arriva al server con l’accesso con passkey', async t => {
    const corpi = [];
    await accediConPasskey(t, { restaConnesso: true, corpi, rispostaAccesso: () => new Response(null, { status: 204 }) });

    assert.equal(corpi.length, 1);
    assert.equal(corpi[0].restaConnesso, true);
    assert.equal(typeof corpi[0].credenziale, 'object');
});

test('senza la spunta, o senza la casella nella pagina, l’accesso con passkey non chiede di restare connessi', async t => {
    for (const restaConnesso of [false, undefined]) {
        const corpi = [];
        await t.test(`casella: ${restaConnesso}`, async st => {
            await accediConPasskey(st, { restaConnesso, corpi, rispostaAccesso: () => new Response(null, { status: 204 }) });
        });
        assert.equal(corpi.length, 1);
        assert.equal('restaConnesso' in corpi[0], false);
    }
});

test('la pagina da riprendere resta su PICUS: un altro indirizzo o uno illeggibile porta alla dashboard', async t => {
    const { paginaDopoAccesso } = await import('../../main/resources/static/js/login.js');

    assert.equal(paginaDopoAccesso('/comunicazioni/42', '', ORIGINE), `${ORIGINE}/comunicazioni/42`);
    assert.equal(paginaDopoAccesso('/opt/dashboard?vista=archivio', '#avvisi', ORIGINE), `${ORIGINE}/opt/dashboard?vista=archivio#avvisi`);
    for (const altrove of ['//altro.example/x', '/\\altro.example/x', 'https://altro.example/x', 'comunicazioni/42', '//[', null, 42]) {
        assert.equal(paginaDopoAccesso(altrove, '', ORIGINE), `${ORIGINE}/`, String(altrove));
    }
});

test('un percorso che normalizzato comincia con due barre apre comunque una pagina di PICUS', async t => {
    const { paginaDopoAccesso } = await import('../../main/resources/static/js/login.js');

    for (const percorso of ['/.//altro.example/x', '/a/..//altro.example/x']) {
        // Il browser risolve rispetto alla pagina di accesso quello che riceve location.assign.
        const aperta = new URL(paginaDopoAccesso(percorso, '#comunicazioni', ORIGINE), `${ORIGINE}/login`);
        assert.equal(aperta.origin, ORIGINE, percorso);
        assert.equal(aperta.hash, '#comunicazioni', percorso);
    }
});
