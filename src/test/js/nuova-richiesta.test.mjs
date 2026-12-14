import test from 'node:test';
import assert from 'node:assert/strict';

import { apriNuovaRichiesta, DATI_RICHIESTA as dati, memoria, rispostaCsrf } from './supporto/modulo-richiesta.mjs';

const pagina = (t, storage, fetch, utente) => apriNuovaRichiesta(t, { storage, fetch, utente });

/** Chiavi di sessionStorage per l'account opt-a: i riferimenti agli invii e la verifica richiesta all'utente. */
const PENDENTE = 'picus:invio-pendente:opt-a';
const VERIFICA = 'picus:invio-da-verificare:opt-a';

test('dopo la perdita della risposta e il reload riprende la stessa chiave senza memorizzare la descrizione', async t => {
    const storage = memoria();
    const chiavi = [];
    let persa = true;
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        chiavi.push(options.headers['Idempotency-Key']);
        if (persa) { persa = false; throw new TypeError('Risposta persa'); }
        return Response.json({ id: 'pratica' });
    };
    await (await pagina(t, storage, fetch)).invia();
    const salvato = [...storage.valori.values()].join();
    assert.ok(salvato, 'il riferimento deve precedere il POST');
    assert.ok(!salvato.includes(dati.description), 'la descrizione resta solo nel modulo');
    const ripresa = await pagina(t, storage, fetch);
    assert.equal(ripresa.nodo('invio-incerto').hidden, false, 'dopo il reload l’invio va verificato');
    await ripresa.invia();
    assert.equal(chiavi.length, 2);
    assert.equal(chiavi[0], chiavi[1], 'il nuovo tentativo usa la stessa chiave');
    assert.equal(ripresa.nodo('conferma').hidden, false, 'la richiesta risulta registrata');
    assert.equal(storage.valori.size, 0, 'a invio riuscito il riferimento si cancella');
});

test('un invio incerto non accetta dati diversi dopo il reload', async t => {
    const storage = memoria();
    let post = 0;
    const fetch = async (url) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        post++; throw new TypeError('Risposta persa');
    };
    await (await pagina(t, storage, fetch)).invia();
    const ripresa = await pagina(t, storage, fetch);
    ripresa.form.elements.description.value = 'Altro bisogno';
    await ripresa.invia();
    assert.equal(post, 1, 'non inviare un nuovo payload con un riferimento incerto');
    assert.equal(ripresa.nodo('campi-invio').disabled, false, 'i dati restano modificabili');
    assert.ok(ripresa.nodo('errore-invio').textContent, 'l’utente sa perché l’invio non parte');
});

test('il recupero è separato per account OPT', async t => {
    const storage = memoria();
    const chiavi = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        chiavi.push(options.headers['Idempotency-Key']); throw new TypeError('Risposta persa');
    };
    await (await pagina(t, storage, fetch, 'opt-a')).invia();
    const altra = await pagina(t, storage, fetch, 'opt-b');
    assert.equal(altra.nodo('invio-incerto').hidden, true, 'un altro account non vede l’invio incerto di opt-a');
    await altra.invia();
    assert.notEqual(chiavi[0], chiavi[1], 'opt-b usa una chiave sua');
    await (await pagina(t, storage, fetch, 'opt-a')).invia();
    assert.equal(chiavi[0], chiavi[2], 'opt-a riprende la propria chiave');
});

test('se il riferimento non può essere conservato non esegue il POST', async t => {
    let post = 0;
    const storage = { getItem() { return null; }, setItem() { throw new Error('Storage non disponibile'); } };
    const ui = await pagina(t, storage, async () => { post++; throw new TypeError('Non deve inviare'); });
    await ui.invia();
    assert.equal(post, 0, 'senza riferimento conservato nessun POST');
    assert.ok(ui.nodo('errore-invio').textContent, 'l’utente sa perché l’invio non parte');
});

test('un rifiuto certo libera il riferimento e consente di correggere i dati', async t => {
    const storage = memoria();
    const chiavi = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        chiavi.push(options.headers['Idempotency-Key']);
        return chiavi.length === 1 ? Response.json({}, { status: 400 }) : Response.json({ id: 'pratica' });
    };
    const ui = await pagina(t, storage, fetch);
    await ui.invia();
    assert.equal(storage.valori.size, 0, 'il rifiuto certo libera il riferimento');
    assert.equal(ui.nodo('campi-invio').disabled, false, 'i dati restano modificabili');
    ui.form.elements.description.value = 'Bisogno corretto';
    await ui.invia();
    assert.notEqual(chiavi[0], chiavi[1], 'i dati corretti partono con una chiave nuova');
    assert.equal(ui.nodo('conferma').hidden, false);
});

test('un 403 dopo un invio incerto non perde il riferimento al successivo reload', async t => {
    const storage = memoria();
    const chiavi = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        chiavi.push(options.headers['Idempotency-Key']);
        if (chiavi.length === 1) throw new TypeError('Risposta persa');
        return chiavi.length === 2 ? Response.json({}, { status: 403 }) : Response.json({ id: 'pratica' });
    };
    await (await pagina(t, storage, fetch)).invia();
    await (await pagina(t, storage, fetch)).invia();
    assert.equal(storage.valori.size, 1, 'il 403 non cancella il riferimento');
    await (await pagina(t, storage, fetch)).invia();
    assert.equal(new Set(chiavi).size, 1, 'tutti i tentativi usano la stessa chiave');
    assert.equal(storage.valori.size, 0, 'a invio riuscito il riferimento si cancella');
});

test('un 400 dopo il reload di un invio incerto consente di correggere il payload rifiutato', async t => {
    const storage = memoria();
    const chiavi = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        chiavi.push(options.headers['Idempotency-Key']);
        if (chiavi.length === 1) throw new TypeError('Risposta persa');
        return chiavi.length === 2 ? Response.json({}, { status: 400 }) : Response.json({ id: 'pratica' });
    };
    await (await pagina(t, storage, fetch)).invia();
    const ripresa = await pagina(t, storage, fetch);
    await ripresa.invia();
    assert.equal(storage.valori.size, 0, 'il 400 libera il riferimento');
    assert.equal(ripresa.nodo('campi-invio').disabled, false, 'il payload rifiutato si può correggere');
    ripresa.form.elements.description.value = 'Descrizione corretta';
    await ripresa.invia();
    assert.equal(chiavi[0], chiavi[1], 'dopo il reload riparte la chiave dell’invio incerto');
    assert.notEqual(chiavi[1], chiavi[2], 'il payload corretto parte con una chiave nuova');
    assert.equal(ripresa.nodo('conferma').hidden, false);
});

test('503 con il codice del rifiuto certo: richiesta non creata, modulo compilato e modificabile, nuovo invio possibile', async t => {
    const storage = memoria();
    const chiavi = [];
    let primo = true;
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        chiavi.push(options.headers['Idempotency-Key']);
        if (primo) {
            primo = false;
            return Response.json({ codice: 'RICHIESTA_NON_REGISTRATA', messaggio: 'Non riusciamo a inviare la richiesta in questo momento: riprova tra qualche minuto', campi: {} }, { status: 503 });
        }
        return Response.json({ id: 'pratica' });
    };
    const p = await pagina(t, storage, fetch);
    await p.invia();
    assert.match(p.nodo('errore-invio').textContent, /riprova tra qualche minuto/);
    assert.equal(p.nodo('invio-incerto').hidden, true, 'nessun invio da verificare: la richiesta non esiste');
    assert.equal(p.nodo('campi-invio').disabled, false, 'i dati restano modificabili');
    assert.equal(p.nodo('btnInvia').textContent, 'Invia richiesta');
    assert.equal(p.form.elements.description.value, 'Esigenza sintetica', 'il modulo resta compilato');
    assert.equal(storage.valori.size, 0, 'nessun riferimento pendente');
    p.form.elements.description.value = 'Altro testo';
    await p.invia();
    assert.equal(chiavi.length, 2, 'il nuovo invio parte');
    assert.equal(p.nodo('conferma').hidden, false);
});

test('503 generico, anche con un messaggio: la richiesta potrebbe esistere, quindi si riprova con la stessa chiave', async t => {
    const storage = memoria();
    const chiavi = [];
    let primo = true;
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        chiavi.push(options.headers['Idempotency-Key']);
        if (primo) {
            primo = false;
            // Il server ha salvato la richiesta, ma al browser arriva un 503 generico al posto dell'esito.
            return Response.json({ codice: 'SERVICE_UNAVAILABLE', messaggio: 'Servizio temporaneamente non disponibile', campi: {} }, { status: 503 });
        }
        return Response.json({ id: 'pratica' });
    };
    const p = await pagina(t, storage, fetch);
    await p.invia();
    assert.equal(p.nodo('invio-incerto').hidden, false, 'l’invio va verificato');
    assert.equal(p.nodo('campi-invio').disabled, true, 'i dati non cambiano finché l’invio non è verificato');
    assert.equal(p.nodo('btnInvia').textContent, 'Riprova lo stesso invio');
    assert.equal(storage.valori.size, 1, 'il riferimento all’invio resta in memoria');
    await p.invia();
    assert.equal(chiavi.length, 2, 'il nuovo tentativo parte');
    assert.equal(chiavi[1], chiavi[0], 'stessa chiave: il server restituisce la richiesta già salvata invece di crearne un’altra');
    assert.equal(p.nodo('conferma').hidden, false);
});

test('il modulo aperto nella prima scheda non prende il token della nuova sessione', async t => {
    const storage = memoria();
    const pratiche = new Map();
    let sessione = 'opt-a';
    let tentativi = 0;
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-' + sessione });
        tentativi++;
        if (options.headers['X-CSRF-TOKEN'] !== 'csrf-' + sessione) return new Response(null, { status: 403 });
        pratiche.set(sessione + ':' + options.headers['Idempotency-Key'], JSON.parse(options.body));
        throw new TypeError('Risposta persa');
    };
    const primaScheda = await pagina(t, storage, fetch);
    await primaScheda.invia();
    const riferimento = storage.getItem(PENDENTE);

    // Un login nella seconda scheda cambia il cookie condiviso, ma il primo modulo resta aperto.
    sessione = 'opt-b';
    await primaScheda.invia();
    assert.equal(pratiche.size, 1, 'il token della nuova sessione non registra pratiche');
    assert.match([...pratiche.keys()][0], /^opt-a:/);
    assert.equal(storage.getItem(PENDENTE), riferimento, 'il riferimento di opt-a resta');
    assert.equal(primaScheda.nodo('btnInvia').disabled, true, 'il vecchio modulo non invia più');
    assert.match(primaScheda.nodo('errore-invio').textContent, /Ricarica la pagina/);
    await primaScheda.invia();
    assert.equal(tentativi, 2, 'un altro invio dal vecchio modulo non parte');
});

test('dopo la verifica può inviare dati diversi e riprendere il riferimento precedente', async t => {
    const storage = memoria();
    const pratiche = new Map();
    const chiavi = [];
    const fetch = async (_url, options) => {
        const chiave = options.headers['Idempotency-Key'];
        chiavi.push(chiave);
        if (!pratiche.has(chiave)) pratiche.set(chiave, JSON.parse(options.body));
        if (chiavi.length === 1) throw new TypeError('Risposta persa');
        return Response.json({ id: chiave });
    };
    await (await pagina(t, storage, fetch)).invia();
    const [{ chiave, impronta }] = JSON.parse(storage.getItem(PENDENTE));
    storage.setItem(PENDENTE, JSON.stringify({ chiave, impronta }));

    const ui = await pagina(t, storage, fetch);
    assert.equal(pratiche.get(chiave).description, dati.description);
    ui.nuovo();
    assert.equal(ui.nodo('invio-incerto').hidden, true, '«Ho verificato» chiude l’avviso');
    assert.equal(ui.nodo('invii-precedenti').hidden, false, 'l’invio precedente resta elencato');
    assert.equal(ui.form.elements.description.value, '', 'il modulo si svuota per la richiesta nuova');
    assert.deepEqual(JSON.parse(storage.getItem(PENDENTE)), [{ chiave, impronta, attivo: false }],
        'il riferimento precedente resta salvato come non attivo');
    ui.form.elements.description.value = 'Un bisogno distinto';
    await ui.invia();
    assert.equal(pratiche.size, 2, 'la richiesta distinta si registra');
    assert.notEqual(chiavi[1], chiave, 'con una chiave nuova');

    await (await pagina(t, storage, fetch)).invia();
    assert.equal(chiavi[2], chiave, 'dopo il reload riparte l’invio precedente con la sua chiave');
    assert.equal(pratiche.size, 2, 'senza duplicati');
    assert.equal(storage.valori.size, 0);
});

const UUID_CANONICO = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Server finto che registra le richieste per chiave: una risposta persa lascia comunque la pratica registrata.
 * Come InvioRichiestaJson, rifiuta con 400 una chiave che non è un UUID canonico prima di consultare il registro,
 * e confronta le chiavi senza distinguere maiuscole e minuscole.
 */
function serverConRegistro({ perdiPrima = false } = {}) {
    const registrate = new Map();
    const ricevute = [];
    let perdi = perdiPrima;
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        const chiave = options.headers['Idempotency-Key'];
        ricevute.push(chiave);
        if (typeof chiave !== 'string' || !UUID_CANONICO.test(chiave)) {
            return Response.json({ messaggio: 'Usa un UUID valido in Idempotency-Key' }, { status: 400 });
        }
        const normalizzata = chiave.toLowerCase();
        if (!registrate.has(normalizzata)) registrate.set(normalizzata, 'pratica-' + (registrate.size + 1));
        if (perdi) { perdi = false; throw new TypeError('Risposta persa'); }
        return Response.json({ id: registrate.get(normalizzata) });
    };
    return { fetch, registrate, ricevute };
}

for (const [caso, valore] of [
    ['non è JSON', '{non è JSON'],
    ['è JSON ma senza la forma di un riferimento', '[{"chiave":"non-una-chiave"}]'],
    ['è un valore JSON qualsiasi', '42']
]) {
    test(`un riferimento che ${caso} non blocca il modulo ma chiede di verificare prima di una chiave nuova`, async t => {
        const storage = memoria();
        storage.setItem(PENDENTE, valore);
        t.mock.method(console, 'warn', () => {});
        const server = serverConRegistro();
        const ui = await pagina(t, storage, server.fetch);

        assert.equal(ui.nodo('btnInvia').disabled, false, 'il modulo si sblocca');
        assert.equal(ui.nodo('campi-invio').disabled, false);
        assert.equal(ui.nodo('invio-incerto').hidden, false, 'si offre «Ho verificato, inizia una nuova richiesta»');
        assert.match(ui.nodo('errore-invio').textContent, /non è leggibile.*Le mie richieste/);

        await ui.invia();
        assert.equal(server.registrate.size, 0, 'senza verifica nessun invio parte con una chiave nuova');
        assert.match(ui.nodo('errore-invio').textContent, /Ho verificato/);
        assert.doesNotMatch(ui.nodo('errore-invio').textContent, /memoria del browser è disabilitata/);

        ui.nuovo();
        await ui.invia();
        assert.equal(server.registrate.size, 1, 'dopo la verifica l’invio parte');
        assert.equal(ui.nodo('conferma').hidden, false);
        assert.equal(storage.valori.size, 0, 'non resta né il riferimento alterato né la richiesta di verifica');
    });
}

test('se il server ha registrato l’invio di cui si è perso il riferimento, non riparte da solo con una chiave nuova', async t => {
    const storage = memoria();
    const server = serverConRegistro({ perdiPrima: true });
    await (await pagina(t, storage, server.fetch)).invia();
    assert.equal(server.registrate.size, 1, 'la pratica è registrata, ma la risposta è andata persa');
    storage.setItem(PENDENTE, '{rotto');
    t.mock.method(console, 'warn', () => {});

    const ripresa = await pagina(t, storage, server.fetch);
    await ripresa.invia();
    const ancora = await pagina(t, storage, server.fetch);
    await ancora.invia();

    assert.equal(server.registrate.size, 1, 'né il primo tentativo né quello dopo un altro reload creano un duplicato');
    assert.equal(storage.getItem(VERIFICA), '1', 'la richiesta di verifica resta anche dopo il reload');
    assert.equal(ancora.nodo('invio-incerto').hidden, false);
});

test('i riferimenti validi accanto a uno alterato restano, e un invio incerto si riprende con la sua chiave', async t => {
    const storage = memoria();
    const server = serverConRegistro({ perdiPrima: true });
    await (await pagina(t, storage, server.fetch)).invia();
    const [chiave] = server.registrate.keys();
    const salvati = JSON.parse(storage.getItem(PENDENTE));
    storage.setItem(PENDENTE, JSON.stringify([...salvati, { chiave: 'alterata' }]));
    t.mock.method(console, 'warn', () => {});

    const ripresa = await pagina(t, storage, server.fetch);
    assert.equal(ripresa.nodo('invio-incerto').hidden, false);
    assert.deepEqual(JSON.parse(storage.getItem(PENDENTE)), salvati, 'resta solo il riferimento valido');
    await ripresa.invia();

    assert.deepEqual([...server.registrate.keys()], [chiave], 'lo stesso invio riparte con la sua chiave, senza duplicati');
    assert.equal(ripresa.nodo('conferma').hidden, false);
    assert.equal(storage.getItem(VERIFICA), '1', 'una richiesta nuova aspetta ancora la verifica');

    const altra = await pagina(t, storage, server.fetch);
    altra.form.elements.description.value = 'Altro bisogno';
    await altra.invia();
    assert.equal(server.registrate.size, 1);
    altra.nuovo();
    await altra.invia();
    assert.equal(server.registrate.size, 2);
    assert.equal(storage.getItem(VERIFICA), null);
});

test('se la richiesta di verifica non si può annotare, il valore alterato resta e la pagina chiede comunque la verifica', async t => {
    const valori = new Map([[PENDENTE, '{rotto']]);
    const storage = {
        valori,
        getItem: k => valori.get(k) ?? null,
        setItem() { throw new Error('Memoria piena'); },
        removeItem: k => valori.delete(k)
    };
    t.mock.method(console, 'warn', () => {});
    const server = serverConRegistro();
    const ui = await pagina(t, storage, server.fetch);

    assert.equal(ui.nodo('btnInvia').disabled, false);
    assert.equal(ui.nodo('invio-incerto').hidden, false);
    await ui.invia();
    assert.equal(server.registrate.size, 0);
    assert.equal(valori.get(PENDENTE), '{rotto', 'al prossimo avvio il valore alterato si riconosce ancora');
});

for (const [caso, chiaveAlterata] of [
    ['36 trattini', '-'.repeat(36)],
    ['i trattini fuori posizione', '0123456789-abcdef-0123-4567-89abcdef'],
    ['un valore non testuale', ['0f8fad5b-d9cb-469f-a165-70867728950e']]
]) {
    test(`una chiave salvata con ${caso} non riparte e una chiave nuova aspetta «Ho verificato»`, async t => {
        const storage = memoria();
        const server = serverConRegistro({ perdiPrima: true });
        await (await pagina(t, storage, server.fetch)).invia();
        assert.equal(server.registrate.size, 1, 'la pratica è registrata, ma la risposta è andata persa');
        const [salvato] = JSON.parse(storage.getItem(PENDENTE));
        storage.setItem(PENDENTE, JSON.stringify([{ ...salvato, chiave: chiaveAlterata }]));
        t.mock.method(console, 'warn', () => {});

        const ripresa = await pagina(t, storage, server.fetch);
        assert.equal(ripresa.nodo('invio-incerto').hidden, false);
        assert.match(ripresa.nodo('errore-invio').textContent, /non è leggibile/);
        await ripresa.invia();
        await ripresa.invia();
        assert.equal(server.ricevute.length, 1, 'né la chiave alterata né una chiave nuova partono prima della verifica');
        assert.equal(ripresa.nodo('invio-incerto').hidden, false);
        assert.equal(storage.getItem(VERIFICA), '1');

        ripresa.nuovo();
        await ripresa.invia();
        assert.equal(server.registrate.size, 2, 'dopo «Ho verificato» parte la richiesta nuova');
        assert.match(server.ricevute.at(-1), UUID_CANONICO);
        assert.equal(ripresa.nodo('conferma').hidden, false);
    });
}

test('una chiave canonica scritta in maiuscolo resta un riferimento valido', async t => {
    const storage = memoria();
    const server = serverConRegistro({ perdiPrima: true });
    await (await pagina(t, storage, server.fetch)).invia();
    const [salvato] = JSON.parse(storage.getItem(PENDENTE));
    storage.setItem(PENDENTE, JSON.stringify([{ ...salvato, chiave: salvato.chiave.toUpperCase() }]));

    const ripresa = await pagina(t, storage, server.fetch);
    await ripresa.invia();

    assert.equal(server.ricevute.at(-1), salvato.chiave.toUpperCase());
    assert.equal(server.registrate.size, 1, 'il server riconosce lo stesso invio');
    assert.equal(ripresa.nodo('conferma').hidden, false);
    assert.equal(storage.getItem(VERIFICA), null);
});

test('dopo un 400 sul riferimento valido «Ho verificato» resta in vista finché un riferimento alterato aspetta la verifica', async t => {
    const storage = memoria();
    const ricevute = [];
    const fetch = async (url, options) => {
        if (url.endsWith('/csrf')) return rispostaCsrf();
        ricevute.push(options.headers['Idempotency-Key']);
        if (ricevute.length === 1) throw new TypeError('Rete assente');
        if (ricevute.length === 2) return Response.json({ messaggio: 'La misura non è più disponibile.' }, { status: 400 });
        return Response.json({ id: 'pratica-nuova' });
    };
    await (await pagina(t, storage, fetch)).invia();
    const salvati = JSON.parse(storage.getItem(PENDENTE));
    storage.setItem(PENDENTE, JSON.stringify([...salvati, { chiave: 'alterata' }]));
    t.mock.method(console, 'warn', () => {});

    const ripresa = await pagina(t, storage, fetch);
    await ripresa.invia();
    assert.equal(ricevute[1], ricevute[0], 'il riferimento valido riparte con la sua chiave');
    assert.match(ripresa.nodo('errore-invio').textContent, /non è più disponibile/);
    assert.equal(ripresa.nodo('invio-incerto').hidden, false, '«Ho verificato» resta in vista dopo il 400');

    await ripresa.invia();
    assert.equal(ricevute.length, 2, 'una chiave nuova aspetta la verifica');
    assert.match(ripresa.nodo('errore-invio').textContent, /Ho verificato/);
    assert.equal(ripresa.nodo('invio-incerto').hidden, false);

    ripresa.nuovo();
    await ripresa.invia();
    assert.equal(ricevute.length, 3, 'la verifica si conclude senza ricaricare la pagina');
    assert.notEqual(ricevute[2], ricevute[0]);
    assert.equal(ripresa.nodo('conferma').hidden, false);
    assert.equal(storage.getItem(VERIFICA), null);
});
