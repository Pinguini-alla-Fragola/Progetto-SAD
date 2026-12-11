/**
 * Passkey (#317): conversioni base64url, formato JSON di PICUS, messaggi e flussi di accesso e
 * registrazione con browser e server simulati.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import {
    aBase64Url, daBase64Url, opzioniAccesso, opzioniCreazione, credenzialeJson, messaggioPasskey, elencoPasskey,
    accediConPasskey, corpoAccesso, registraPasskey, rimuoviPasskey, rinominaPasskey, PasskeyNonRiconosciuta
} from '../../main/resources/static/js/passkey.js';

const byte = (...valori) => Uint8Array.from(valori).buffer;
const leggi = buffer => [...new Uint8Array(buffer)];

function simula(t, { navigatore, risposte }) {
    const chiamate = [];
    const originali = Object.fromEntries(['fetch', 'navigator'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'navigator', { configurable: true, writable: true, value: navigatore });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            chiamate.push({ url, metodo: opzioni.method ?? 'GET', corpo: opzioni.body && JSON.parse(opzioni.body), headers: opzioni.headers });
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            return risposte[url]?.() ?? new Response(null, { status: 404 });
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    return chiamate;
}

test('base64url senza riempimento, andata e ritorno anche per byte alti', () => {
    const valori = byte(0, 1, 250, 251, 252, 253, 254, 255);
    const testo = aBase64Url(valori);
    assert.doesNotMatch(testo, /[+/=]/);
    assert.deepEqual(leggi(daBase64Url(testo)), leggi(valori));
    assert.deepEqual(leggi(daBase64Url('-_8')), [251, 255]);
});

test('le opzioni del server diventano binarie dove il browser lo richiede', () => {
    const creazione = opzioniCreazione({
        rp: { name: 'PICUS', id: 'picus.test' }, user: { name: 'a@b.it', id: aBase64Url(byte(7)), displayName: 'A' },
        challenge: aBase64Url(byte(1, 2)), excludeCredentials: [{ type: 'public-key', id: aBase64Url(byte(9)) }]
    });
    assert.deepEqual(leggi(creazione.challenge), [1, 2]);
    assert.deepEqual(leggi(creazione.user.id), [7]);
    assert.equal(creazione.user.name, 'a@b.it');
    assert.deepEqual(leggi(creazione.excludeCredentials[0].id), [9]);

    const accesso = opzioniAccesso({ challenge: aBase64Url(byte(3)), rpId: 'picus.test' });
    assert.deepEqual(leggi(accesso.challenge), [3]);
    assert.deepEqual(accesso.allowCredentials, []);
});

test('la credenziale del browser si serializza nel formato WebAuthn', () => {
    const registrata = credenzialeJson({
        id: 'abc', rawId: byte(1), type: 'public-key', authenticatorAttachment: 'platform',
        getClientExtensionResults: () => ({ credProps: { rk: true } }),
        response: { attestationObject: byte(2), clientDataJSON: byte(3), getTransports: () => ['internal'] }
    });
    assert.deepEqual(registrata, {
        id: 'abc', rawId: 'AQ', type: 'public-key', clientExtensionResults: { credProps: { rk: true } },
        authenticatorAttachment: 'platform',
        response: { clientDataJSON: 'Aw', attestationObject: 'Ag', transports: ['internal'] }
    });
    const firmata = JSON.parse(JSON.stringify(credenzialeJson({
        id: 'abc', rawId: byte(1), type: 'public-key', authenticatorAttachment: null,
        response: { authenticatorData: byte(4), clientDataJSON: byte(3), signature: byte(5), userHandle: null }
    })));
    assert.deepEqual(firmata.response, { clientDataJSON: 'Aw', authenticatorData: 'BA', signature: 'BQ' });
    assert.equal('authenticatorAttachment' in firmata, false);
    assert.deepEqual(firmata.clientExtensionResults, {});
});

test('i messaggi distinguono annullamento, passkey non riconosciuta, già presente e altri errori', () => {
    assert.match(messaggioPasskey(Object.assign(new Error(), { name: 'NotAllowedError' })), /annullata/);
    assert.match(messaggioPasskey(Object.assign(new Error(), { name: 'InvalidStateError' })), /già registrata/);
    assert.match(messaggioPasskey(new PasskeyNonRiconosciuta()), /non riconosciuta/);
    // Fuori dalla verifica dell'accesso un 401 è la sessione terminata, non la passkey.
    assert.match(messaggioPasskey(new ErroreHttp(401)), /sessione è terminata/);
    assert.match(messaggioPasskey(new ErroreHttp(429)), /Troppi tentativi/);
    assert.equal(messaggioPasskey(new ErroreHttp(400, { messaggio: 'Nome troppo lungo' })), 'Nome troppo lungo');
    assert.match(messaggioPasskey(new ErroreHttp(500)), /Passkey non disponibile/);
    assert.match(messaggioPasskey(new TypeError('x')), /password/);
});

test('elenca le passkey dell’account corrente', async t => {
    const voci = [{ id: '1', etichetta: 'Telefono' }];
    simula(t, { risposte: { '/api/utenze/passkey': () => Response.json(voci) } });
    assert.deepEqual(await elencoPasskey(), voci);
});

test('accesso: opzioni con CSRF, cerimonia del browser e verifica sul server', async t => {
    let richiesta;
    const chiamate = simula(t, {
        navigatore: { credentials: { get: async opzioni => {
            richiesta = opzioni;
            return { id: 'cred', rawId: byte(1), type: 'public-key',
                response: { authenticatorData: byte(4), clientDataJSON: byte(3), signature: byte(5), userHandle: byte(6) } };
        } } },
        risposte: {
            '/api/auth/passkey/opzioni': () => Response.json({ publicKey: { challenge: 'AQI', rpId: 'picus.test', allowCredentials: [] } }),
            '/api/auth/passkey/accesso': () => new Response(null, { status: 204 })
        }
    });

    assert.equal(await accediConPasskey(), null, 'senza una pagina da riprendere il server risponde 204');

    assert.deepEqual(leggi(richiesta.publicKey.challenge), [1, 2]);
    const [opzioni, verifica] = chiamate.filter(c => c.metodo === 'POST');
    assert.equal(opzioni.url, '/api/auth/passkey/opzioni');
    assert.equal(opzioni.headers['X-CSRF-TOKEN'], 'csrf');
    assert.equal(verifica.url, '/api/auth/passkey/accesso');
    assert.equal(verifica.corpo.credenziale.response.userHandle, 'Bg');
});

test('il corpo dell’accesso porta restaConnesso solo se l’utente l’ha scelto', () => {
    const credenziale = { id: 'c' };
    assert.deepEqual(corpoAccesso(credenziale, true), { credenziale, restaConnesso: true });
    assert.deepEqual(corpoAccesso(credenziale, false), { credenziale });
    assert.deepEqual(corpoAccesso(credenziale), { credenziale });
    assert.deepEqual(corpoAccesso(credenziale, 'on'), { credenziale }, 'solo il booleano vero conta');
});

test('accesso partito da una pagina protetta: il server indica la pagina da riaprire', async t => {
    simula(t, {
        navigatore: { credentials: { get: async () => ({ id: 'c', rawId: byte(1), type: 'public-key',
            response: { authenticatorData: byte(4), clientDataJSON: byte(3), signature: byte(5), userHandle: null } }) } },
        risposte: {
            '/api/auth/passkey/opzioni': () => Response.json({ publicKey: { challenge: 'AQ' } }),
            '/api/auth/passkey/accesso': () => Response.json({ destinazione: '/comunicazioni/42' })
        }
    });

    assert.equal(await accediConPasskey(), '/comunicazioni/42');
});

test('accesso rifiutato dal server: errore 401 con il messaggio della passkey', async t => {
    simula(t, {
        navigatore: { credentials: { get: async () => ({ id: 'c', rawId: byte(1), type: 'public-key',
            response: { authenticatorData: byte(4), clientDataJSON: byte(3), signature: byte(5), userHandle: null } }) } },
        risposte: {
            '/api/auth/passkey/opzioni': () => Response.json({ publicKey: { challenge: 'AQ' } }),
            '/api/auth/passkey/accesso': () => new Response(null, { status: 401 })
        }
    });
    await assert.rejects(accediConPasskey(), causa => causa instanceof PasskeyNonRiconosciuta && /non riconosciuta/.test(messaggioPasskey(causa)));
});

test('registrazione e rimozione confermano la password sugli endpoint dell’account', async t => {
    const chiamate = simula(t, {
        navigatore: { credentials: { create: async () => ({ id: 'nuova', rawId: byte(1), type: 'public-key',
            response: { attestationObject: byte(2), clientDataJSON: byte(3) } }) } },
        risposte: {
            '/api/utenze/passkey/registrazione/opzioni': () => Response.json({ publicKey: {
                challenge: 'AQ', user: { id: 'Bw', name: 'a', displayName: 'A' }, rp: { name: 'PICUS' }
            } }),
            '/api/utenze/passkey/registrazione/conferma': () => Response.json({ id: 'nuova', etichetta: 'Telefono' }, { status: 201 }),
            '/api/utenze/passkey/ab%2Fc/rimozione': () => new Response(null, { status: 204 })
        }
    });

    const password = 'valore di prova';
    await registraPasskey('Telefono', password);
    await rimuoviPasskey('ab/c', password);

    const [opzioni, registrazione, rimozione] = chiamate.filter(c => c.metodo === 'POST');
    assert.deepEqual(opzioni.corpo, { etichetta: 'Telefono', password });
    assert.deepEqual(Object.keys(registrazione.corpo), ['credenziale']);
    assert.equal(registrazione.corpo.credenziale.id, 'nuova');
    assert.deepEqual(registrazione.corpo.credenziale.response.transports, []);
    assert.deepEqual(rimozione.corpo, { password });
});

test('il nuovo nome va con PUT sull’etichetta della passkey, senza password', async t => {
    const chiamate = simula(t, {
        navigatore: {},
        risposte: {
            '/api/utenze/passkey/ab%2Fc/etichetta': () => Response.json({ id: 'ab/c', etichetta: 'Portatile' })
        }
    });

    assert.deepEqual(await rinominaPasskey('ab/c', 'Portatile'), { id: 'ab/c', etichetta: 'Portatile' });
    const [rinomina] = chiamate.filter(c => c.metodo === 'PUT');
    assert.equal(rinomina.url, '/api/utenze/passkey/ab%2Fc/etichetta');
    assert.deepEqual(rinomina.corpo, { etichetta: 'Portatile' });
});
