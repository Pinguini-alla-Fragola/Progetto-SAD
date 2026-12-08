import test from 'node:test';
import assert from 'node:assert/strict';
import { api, dimenticaTokenCsrf, ErroreHttp, usaChiaveSblocco } from '../../main/resources/static/js/area-client.js';

test('conserva messaggio e campi controllati restituiti dal backend', () => {
    const errore = new ErroreHttp(400, { messaggio: 'Controlla i campi della richiesta', campi: { comuneCodice: 'Seleziona un comune' } });
    assert.equal(errore.message, 'Controlla i campi della richiesta');
    assert.deepEqual(errore.campi, { comuneCodice: 'Seleziona un comune' });
});

test('invia Idempotency-Key e CSRF senza aggiungere campi al corpo', async t => {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, options) => {
        chiamate.push({ url, ...options });
        return Response.json(url.endsWith('/csrf') ? { headerName: 'X-CSRF-TOKEN', token: 'token' } : { id: 'pratica' });
    });
    const body = { misuraId: 1, tipoDestinatario: 'PERSONA', comuneCodice: '063049', description: null };
    await api('/api/richieste', { method: 'POST', body, headers: { 'Idempotency-Key': 'riferimento' } });
    assert.equal(chiamate[1].headers['Idempotency-Key'], 'riferimento');
    assert.equal(chiamate[1].headers['X-CSRF-TOKEN'], 'token');
    assert.deepEqual(JSON.parse(chiamate[1].body), body);
});

test('una pagina HTML dopo un redirect non viene scambiata per un salvataggio riuscito', async t => {
    t.mock.method(globalThis, 'fetch', async () => new Response('<html>Login</html>', { headers: { 'Content-Type': 'text/html' } }));
    await assert.rejects(api('/api/richieste/mie'), ErroreHttp);
});

test('traduce la sessione scaduta e accetta una risposta 204', async t => {
    t.mock.method(globalThis, 'fetch', async () => new Response(null, { status: 401 }));
    await assert.rejects(api('/api/richieste/mie'), err => err.stato === 401 && /sessione/i.test(err.message));
    globalThis.fetch = async () => new Response(null, { status: 204 });
    assert.equal(await api('/api/auth/logout'), null);
});

test('passa il corpo JSON integro alla decodifica opzionale', async t => {
    const grezzo = '{"lungo":9223372036854775807}';
    t.mock.method(globalThis, 'fetch', async () => new Response(
        grezzo,
        { status: 200, headers: { 'Content-Type': 'application/json' } }
    ));
    const parsed = await api('/api/monitoraggio/schede-operatore/sch-1', {
        decodificaJson: testo => ({ testo })
    });
    assert.deepEqual(parsed, { testo: grezzo });
});

test('bodyJson invia una stringa JSON già serializzata con Content-Type e CSRF senza doppia codifica', async t => {
    dimenticaTokenCsrf();
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, options) => {
        chiamate.push({ url, ...options });
        return Response.json(url.endsWith('/csrf') ? { headerName: 'X-CSRF-TOKEN', token: 'token-json' } : { id: 'ok' });
    });
    const grezzo = '{"ore":1234567890123.123456,"costoOrarioLordo":9999999999999.999999}';
    await api('/api/monitoraggio/schede-operatore', { method: 'POST', body: grezzo, bodyJson: true });
    assert.equal(chiamate[1].headers['Content-Type'], 'application/json');
    assert.equal(chiamate[1].headers['X-CSRF-TOKEN'], 'token-json');
    assert.equal(chiamate[1].body, grezzo);
});

test('il token CSRF si legge una volta e si riusa per le modifiche successive', async t => {
    dimenticaTokenCsrf();
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, options) => {
        chiamate.push({ url, ...options });
        return Response.json(url.endsWith('/csrf') ? { headerName: 'X-CSRF-TOKEN', token: 'unico' } : { ok: true });
    });
    await api('/api/opt', { method: 'POST', body: {} });
    await api('/api/opt', { method: 'POST', body: {} });
    assert.equal(chiamate.filter(c => c.url === '/api/auth/csrf').length, 1);
    assert.deepEqual(chiamate.filter(c => c.method === 'POST').map(c => c.headers['X-CSRF-TOKEN']), ['unico', 'unico']);
});

test('un 403 su una modifica rilegge il token e riprova una sola volta', async t => {
    dimenticaTokenCsrf();
    let token = 'vecchio';
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, options) => {
        chiamate.push({ url, ...options });
        if (url.endsWith('/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token });
        if (options.headers['X-CSRF-TOKEN'] === 'vecchio') {
            token = 'nuovo';
            return Response.json({}, { status: 403 });
        }
        return Response.json({ ok: true });
    });
    assert.deepEqual(await api('/api/opt', { method: 'POST', body: {} }), { ok: true });
    assert.equal(chiamate.filter(c => c.method === 'POST').length, 2);
});

test('letture identiche contemporanee condividono una richiesta e ricevono copie indipendenti', async t => {
    let richieste = 0;
    t.mock.method(globalThis, 'fetch', async () => {
        richieste++;
        return Response.json([{ id: 1 }]);
    });
    const [a, b] = await Promise.all([api('/api/catalogo/misure'), api('/api/catalogo/misure')]);
    assert.equal(richieste, 1);
    assert.deepEqual(a, b);
    a.push({ id: 2 });
    assert.equal(b.length, 1);
    await api('/api/catalogo/misure');
    assert.equal(richieste, 2, 'a lettura conclusa la richiesta successiva torna al server');
});

test('la chiave dello sblocco parte con ogni richiesta finché la pagina la usa, senza togliere quella esplicita', async t => {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        chiamate.push({ url, ...opzioni });
        return Response.json(url.endsWith('/csrf') ? { headerName: 'X-CSRF-TOKEN', token: 'token' } : {});
    });
    t.after(() => usaChiaveSblocco(null));
    usaChiaveSblocco('chiave-1');
    await api('/api/richieste/privacy');
    await api('/api/impostazioni/sblocco', { method: 'DELETE', headers: { 'X-Sblocco-Impostazioni': 'chiave-0' } });
    usaChiaveSblocco(null);
    await api('/api/richieste/privacy');

    const intestazioni = chiamate.filter(({ url }) => !url.endsWith('/csrf')).map(({ headers }) => headers['X-Sblocco-Impostazioni']);
    assert.deepEqual(intestazioni, ['chiave-1', 'chiave-0', undefined]);
});

test('letture uguali con chiavi diverse non condividono la risposta: una lettura vale per la sua apertura', async t => {
    let richieste = 0;
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        richieste++;
        return Response.json({ chiave: opzioni.headers['X-Sblocco-Impostazioni'] ?? null });
    });
    t.after(() => usaChiaveSblocco(null));
    const senza = api('/api/richieste/privacy');
    usaChiaveSblocco('chiave-1');
    const con = api('/api/richieste/privacy');
    assert.deepEqual(await Promise.all([senza, con]), [{ chiave: null }, { chiave: 'chiave-1' }]);
    assert.equal(richieste, 2);
});

test('keepalive parte solo se chiesto, anche quando la modifica rilegge il token CSRF', async t => {
    dimenticaTokenCsrf();
    const chiamate = [];
    let primo = true;
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        chiamate.push({ url, ...opzioni });
        if (url.endsWith('/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'token' });
        if (primo) {
            primo = false;
            return new Response(null, { status: 403 });
        }
        return new Response(null, { status: 204 });
    });
    await api('/api/impostazioni/sblocco', { method: 'DELETE', keepalive: true });
    await api('/api/impostazioni/sblocco', { method: 'DELETE' });
    const annullamenti = chiamate.filter(({ url }) => !url.endsWith('/csrf'));
    assert.deepEqual(annullamenti.map(({ keepalive }) => keepalive), [true, true, undefined]);
});
