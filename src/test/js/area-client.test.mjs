import test from 'node:test';
import assert from 'node:assert/strict';
import {
    api, ATTESA_LETTURA, dimenticaTokenCsrf, ErroreHttp, esci, INTESTAZIONE_LETTURA_AUTOMATICA, usaChiaveSblocco
} from '../../main/resources/static/js/area-client.js';
import { rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';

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
    const fetch = t.mock.method(globalThis, 'fetch', async () => new Response(null, { status: 401 }));
    await assert.rejects(api('/api/richieste/mie'), err => err.stato === 401 && /sessione/i.test(err.message));
    fetch.mock.mockImplementation(async () => new Response(null, { status: 204 }));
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

test('la chiave dello sblocco parte solo con le chiamate che la chiedono, senza togliere quella esplicita', async t => {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        chiamate.push({ url, ...opzioni });
        return Response.json(url.endsWith('/csrf') ? { headerName: 'X-CSRF-TOKEN', token: 'token' } : {});
    });
    t.after(() => usaChiaveSblocco(null));
    usaChiaveSblocco('chiave-1');
    await api('/api/richieste/privacy', { sblocco: true });
    await api('/api/richieste/mie');
    await api('/api/impostazioni/sblocco', { method: 'DELETE', headers: { 'X-Sblocco-Impostazioni': 'chiave-0' } });
    usaChiaveSblocco(null);
    await api('/api/richieste/privacy', { sblocco: true });

    const intestazioni = chiamate.filter(({ url }) => !url.endsWith('/csrf')).map(({ headers }) => headers['X-Sblocco-Impostazioni']);
    assert.deepEqual(intestazioni, ['chiave-1', undefined, 'chiave-0', undefined],
        'le altre chiamate della pagina non portano la chiave delle impostazioni');
});

test('letture uguali con chiavi diverse non condividono la risposta: una lettura vale per la sua apertura', async t => {
    let richieste = 0;
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        richieste++;
        return Response.json({ chiave: opzioni.headers['X-Sblocco-Impostazioni'] ?? null });
    });
    t.after(() => usaChiaveSblocco(null));
    const senza = api('/api/richieste/privacy', { sblocco: true });
    usaChiaveSblocco('chiave-1');
    const con = api('/api/richieste/privacy', { sblocco: true });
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

/** Server che rifiuta il primo token CSRF con un 403 e accetta i successivi; `alRinnovo` gira durante il rinnovo. */
function serverConTokenScaduto(t, alRinnovo = () => undefined) {
    dimenticaTokenCsrf();
    const chiamate = [];
    let letture = 0;
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        chiamate.push({ url, ...opzioni });
        if (url.endsWith('/csrf')) {
            letture++;
            if (letture > 1) alRinnovo();
            return Response.json({ headerName: 'X-CSRF-TOKEN', token: `token-${letture}` });
        }
        return opzioni.headers['X-CSRF-TOKEN'] === 'token-1' ? Response.json({}, { status: 403 }) : Response.json({ ok: true });
    });
    t.after(() => usaChiaveSblocco(null));
    const modifiche = () => chiamate.filter(({ url }) => !url.endsWith('/csrf'));
    return { chiamate, modifiche };
}

test('il ritento dopo un token scaduto riparte con la chiave dell’apertura in cui la modifica è nata', async t => {
    const server = serverConTokenScaduto(t);
    usaChiaveSblocco('chiave-1');
    assert.deepEqual(await api('/api/richieste/privacy', { method: 'PUT', body: {}, sblocco: true }), { ok: true });
    assert.deepEqual(server.modifiche().map(({ headers }) => headers['X-Sblocco-Impostazioni']), ['chiave-1', 'chiave-1']);
    assert.deepEqual(server.modifiche().map(({ headers }) => headers['X-CSRF-TOKEN']), ['token-1', 'token-2']);
});

test('se durante il rinnovo del token comincia un’altra apertura, la modifica non riparte e il 403 arriva a chi ha chiamato', async t => {
    const server = serverConTokenScaduto(t, () => usaChiaveSblocco('chiave-2'));
    usaChiaveSblocco('chiave-1');
    await assert.rejects(api('/api/richieste/privacy', { method: 'PUT', body: {}, sblocco: true }), { stato: 403 });
    assert.equal(server.modifiche().length, 1);
});

test('se l’apertura finisce prima del 403, la modifica non riparte e il token non si rilegge', async t => {
    const server = serverConTokenScaduto(t);
    usaChiaveSblocco('chiave-1');
    const modifica = api('/api/richieste/privacy', { method: 'PUT', body: {}, sblocco: true });
    usaChiaveSblocco(null);
    await assert.rejects(modifica, { stato: 403 });
    assert.equal(server.modifiche().length, 1);
    assert.equal(server.chiamate.filter(({ url }) => url.endsWith('/csrf')).length, 1);
});

test('il 403 delle impostazioni bloccate arriva subito a chi ha chiamato, senza ripetere la modifica', async t => {
    dimenticaTokenCsrf();
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        chiamate.push({ url, ...opzioni });
        if (url.endsWith('/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'token' });
        return Response.json({ codice: 'IMPOSTAZIONI_BLOCCATE', messaggio: 'Le impostazioni sono bloccate.' }, { status: 403 });
    });
    t.after(() => usaChiaveSblocco(null));
    usaChiaveSblocco('chiave-1');
    await assert.rejects(api('/api/richieste/privacy', { method: 'PUT', body: {}, sblocco: true }),
        { stato: 403, codice: 'IMPOSTAZIONI_BLOCCATE', message: 'Le impostazioni sono bloccate.' });
    assert.equal(chiamate.filter(({ method }) => method === 'PUT').length, 1);
    assert.equal(chiamate.filter(({ url }) => url.endsWith('/csrf')).length, 1, 'il token non si rilegge');
});

test('una lettura automatica porta l’intestazione e non si unisce a letture già partite', async t => {
    const chiamate = [];
    const { risposta, consegna } = rispostaInSospeso();
    t.mock.method(globalThis, 'fetch', (url, options) => {
        chiamate.push({ url, headers: options.headers });
        return chiamate.length === 1 ? risposta : Promise.resolve(Response.json({ nonLette: 2 }));
    });
    const primaDelSegnale = api('/api/notifiche/non-lette');
    const dopoIlSegnale = await api('/api/notifiche/non-lette', { automatica: true });
    consegna(Response.json({ nonLette: 1 }));

    assert.deepEqual(dopoIlSegnale, { nonLette: 2 }, 'la lettura dopo il segnale va al server');
    assert.deepEqual(await primaDelSegnale, { nonLette: 1 });
    assert.equal(chiamate[0].headers[INTESTAZIONE_LETTURA_AUTOMATICA], undefined);
    assert.equal(chiamate[1].headers[INTESTAZIONE_LETTURA_AUTOMATICA], '1');
    assert.equal((await api('/api/notifiche/non-lette')).nonLette, 2);
    assert.equal(chiamate[2].headers[INTESTAZIONE_LETTURA_AUTOMATICA], undefined, 'l’indicazione vale per una chiamata');
});

test('letture e comandi di chi usa la pagina durante una lettura automatica restano attività dell’utente', async t => {
    const chiamate = [];
    const { risposta, consegna } = rispostaInSospeso();
    t.mock.method(globalThis, 'fetch', (url, options) => {
        chiamate.push({ url, method: options.method, headers: options.headers });
        if (url.endsWith('/csrf')) return Promise.resolve(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'token' }));
        if (url === '/api/notifiche/non-lette') return risposta;
        return Promise.resolve(Response.json({ elementi: [] }));
    });
    const automatica = api('/api/notifiche/non-lette', { automatica: true });
    await api('/api/richieste/mie?pagina=0');
    await api('/api/notifiche/lettura', { method: 'POST', body: {} });
    consegna(Response.json({ nonLette: 1 }));
    await automatica;

    const intestazione = url => chiamate.find(chiamata => chiamata.url === url).headers[INTESTAZIONE_LETTURA_AUTOMATICA];
    assert.equal(intestazione('/api/notifiche/non-lette'), '1');
    assert.equal(intestazione('/api/richieste/mie?pagina=0'), undefined);
    assert.equal(intestazione('/api/notifiche/lettura'), undefined);
});

test('una lettura con signal lo passa a fetch e non si unisce alle letture già partite', async t => {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        chiamate.push(opzioni);
        return Response.json({ id: chiamate.length });
    });
    const controllo = new AbortController();
    const [condivisa, conSegnale] = await Promise.all([
        api('/api/elenco-segnale'),
        api('/api/elenco-segnale', { signal: controllo.signal })
    ]);
    assert.equal(chiamate.length, 2, 'la lettura annullabile va comunque al server');
    controllo.abort();
    assert.equal(chiamate[0].signal.aborted, false, 'la lettura condivisa non dipende dal segnale di un altro');
    assert.equal(chiamate[1].signal.aborted, true);
    assert.notDeepEqual(condivisa, conSegnale);
});

test('una lettura annullata rifiuta con AbortError, anche se il corpo era già arrivato', async t => {
    const controllo = new AbortController();
    t.mock.method(globalThis, 'fetch', async () => {
        controllo.abort();
        return Response.json({ id: 'arrivato tardi' });
    });
    await assert.rejects(api('/api/elenco-annullato', { signal: controllo.signal }), causa => causa.name === 'AbortError');
});

test('con timeout la chiamata si annulla se il server non risponde in tempo', async t => {
    // Come fetch: un segnale già scattato rifiuta subito, altrimenti si aspetta che scatti.
    t.mock.method(globalThis, 'fetch', (url, { signal }) => new Promise((risolvi, rifiuta) => {
        if (signal.aborted) rifiuta(signal.reason);
        signal.addEventListener('abort', () => rifiuta(signal.reason));
    }));
    // In Node la scadenza non tiene vivo il processo: un timer la accompagna finché non scatta.
    const vivo = setTimeout(() => undefined, 1_000);
    t.after(() => clearTimeout(vivo));
    await assert.rejects(api('/api/lenta', { timeout: 5 }), causa => causa.name === 'TimeoutError');
    const controllo = new AbortController();
    const annullabile = api('/api/lenta', { timeout: 60_000, signal: controllo.signal });
    controllo.abort();
    await assert.rejects(annullabile, causa => causa.name === 'AbortError', 'vale anche il segnale di chi chiama');
});

test('senza un limite proprio una lettura scade da sola e resta condivisa; una modifica aspetta', async t => {
    dimenticaTokenCsrf();
    const scadenze = [];
    t.mock.method(AbortSignal, 'timeout', attesa => {
        const controllo = new AbortController();
        scadenze.push({ attesa, scatta: () => controllo.abort(new DOMException('scaduta', 'TimeoutError')) });
        return controllo.signal;
    });
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', (url, opzioni) => {
        chiamate.push({ url, ...opzioni });
        if (url.endsWith('/csrf')) return Promise.resolve(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'token' }));
        if (opzioni.method !== 'GET') return Promise.resolve(Response.json({ id: 'salvata' }));
        return new Promise((risolvi, rifiuta) => {
            opzioni.signal.addEventListener('abort', () => rifiuta(opzioni.signal.reason));
        });
    });

    const letture = Promise.allSettled([api('/api/appesa'), api('/api/appesa')]);
    assert.equal(chiamate.length, 0, 'la richiesta parte dopo la preparazione delle intestazioni');
    await new Promise(setImmediate);
    assert.equal(chiamate.length, 1, 'due letture uguali fanno una sola richiesta');
    assert.deepEqual(scadenze.map(({ attesa }) => attesa), [ATTESA_LETTURA]);
    scadenze[0].scatta();
    assert.deepEqual((await letture).map(({ reason }) => reason.name), ['TimeoutError', 'TimeoutError']);

    await api('/api/richieste', { method: 'POST', body: {} });
    assert.equal(chiamate.at(-1).signal, undefined, 'interrompere una modifica lascerebbe incerto l’esito');
});

test('dove il browser non sa unire i segnali la lettura conserva quello di chi chiama', async t => {
    const originale = AbortSignal.any;
    AbortSignal.any = undefined;
    t.after(() => { AbortSignal.any = originale; });
    const fetch = t.mock.method(globalThis, 'fetch', async () => Response.json({ id: 1 }));
    const controllo = new AbortController();
    await api('/api/elenco', { signal: controllo.signal });
    assert.equal(fetch.mock.calls[0].arguments[1].signal, controllo.signal);
});

/** Server che concede il token CSRF e risponde al logout con lo stato dato; la pagina registra dove si va. */
function serverDiUscita(t, statoLogout) {
    dimenticaTokenCsrf();
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        chiamate.push({ url, metodo: opzioni.method ?? 'GET', intestazioni: opzioni.headers ?? {} });
        if (url.endsWith('/api/auth/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'token' });
        return new Response(statoLogout === 204 ? null : '{}', {
            status: statoLogout, headers: { 'Content-Type': 'application/json' }
        });
    });
    const pagine = [];
    sostituisciGlobale(t, 'location', { assign: indirizzo => pagine.push(indirizzo) });
    return { chiamate, pagine };
}

test('esci chiude la sessione con un POST protetto da CSRF e torna alla pagina di accesso', async t => {
    const { chiamate, pagine } = serverDiUscita(t, 204);

    await esci();

    const logout = chiamate.find(c => c.url === '/api/auth/logout');
    assert.equal(logout.metodo, 'POST');
    assert.equal(logout.intestazioni['X-CSRF-TOKEN'], 'token');
    assert.deepEqual(pagine, ['/login?logout']);
});

test('esci con la sessione già scaduta (401) torna comunque alla pagina di accesso', async t => {
    const { pagine } = serverDiUscita(t, 401);

    await esci();

    assert.deepEqual(pagine, ['/login?logout']);
});

/** Memoria del browser con le chiavi enumerabili, come localStorage. */
function memoriaFinta(voci) {
    return Object.defineProperties({ ...voci }, {
        removeItem: { value(chiave) { delete this[chiave]; } }
    });
}

test('esci toglie dal browser le bozze delle comunicazioni e lascia le altre preferenze', async t => {
    serverDiUscita(t, 204);
    const memoria = sostituisciGlobale(t, 'localStorage', memoriaFinta({
        'picus:bozza-comunicazione:7': '{}', 'picus:bozza-comunicazione:8': '{}', 'picus.sidebar': 'chiusa'
    }));
    const pagina = new EventTarget();
    sostituisciGlobale(t, 'addEventListener', pagina.addEventListener.bind(pagina));

    await esci();
    assert.deepEqual(Object.keys(memoria), ['picus.sidebar']);

    memoria['picus:bozza-comunicazione:7'] = '{}';
    pagina.dispatchEvent(new Event('pagehide'));
    assert.deepEqual(Object.keys(memoria), ['picus.sidebar'], 'anche una bozza salvata mentre la pagina si chiude');
});

test('esci porta alla pagina di accesso anche se il browser nega la memoria', async t => {
    const { pagine } = serverDiUscita(t, 204);
    sostituisciGlobale(t, 'localStorage', null);
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, get() { throw new Error('SecurityError'); } });

    await esci();
    assert.deepEqual(pagine, ['/login?logout']);
});

for (const stato of [403, 500, 503]) {
    test(`esci con una risposta ${stato} lascia la pagina com’è e passa l’errore al menu`, async t => {
        const { pagine } = serverDiUscita(t, stato);

        const memoria = sostituisciGlobale(t, 'localStorage', memoriaFinta({ 'picus:bozza-comunicazione:7': '{}' }));
        await assert.rejects(esci(), errore => errore.stato === stato);
        assert.deepEqual(Object.keys(memoria), ['picus:bozza-comunicazione:7'], 'chi resta dentro conserva la bozza');
        assert.deepEqual(pagine, []);
    });
}
