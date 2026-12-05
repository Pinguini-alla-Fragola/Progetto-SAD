/**
 * Avvisi email di una comunicazione (#320): etichette, riepilogo, ripetizione degli avvisi non riusciti e
 * aggiornamento degli avvisi in coda.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { avvisiEmail, descriviAvviso, statoAvvisoDestinatario } from '../../main/resources/static/js/avvisi-email.js';

function prepara(t, rispondi) {
    const chiamate = [];
    const originali = Object.fromEntries(['document', 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    const documento = { createElement: tag => new NodoFinto(tag), activeElement: null };
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            chiamate.push({ url, metodo: opzioni.method ?? 'GET' });
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            return rispondi(url, opzioni);
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    return { chiamate, documento };
}

const avviso = (destinatarioId, stato, tentativi = 1) => ({ destinatarioId, nomeVisualizzato: destinatarioId, stato, tentativi, aggiornatoIl: '2026-12-05T08:00:00Z' });
const parti = controllo => {
    const [titolo, riepilogo, nota, ripeti, esito] = controllo.sezione.children;
    return { titolo, riepilogo, nota, ripeti, esito };
};

test('ogni stato ha la sua etichetta e il suo tono; l’avviso in coda dopo un errore dice che si riprova', () => {
    assert.deepEqual(descriviAvviso(avviso('a', 'IN_CODA', 0)), { testo: 'In invio', tono: 'attesa' });
    assert.deepEqual(descriviAvviso(avviso('a', 'IN_CODA', 2)), { testo: 'In invio', tono: 'attesa' });
    assert.deepEqual(descriviAvviso(avviso('a', 'INVIATO')), { testo: 'Inviato', tono: 'ok' });
    assert.deepEqual(descriviAvviso(avviso('a', 'SIMULATO')), { testo: 'Non inviato (posta non configurata)', tono: 'neutro' });
    assert.deepEqual(descriviAvviso(avviso('a', 'NON_RIUSCITO')), { testo: 'Non inviato', tono: 'errore' });
    assert.deepEqual(descriviAvviso(avviso('a', 'DESTINATARIO_NON_ATTIVO')), { testo: 'Non inviato (account non più attivo)', tono: 'neutro' });
    assert.deepEqual(descriviAvviso(avviso('a', 'NUOVO')), { testo: 'NUOVO', tono: 'neutro' });
});

test('la riga del destinatario distingue l’avviso email dalla ricezione', t => {
    prepara(t, () => Response.json([]));
    const voce = statoAvvisoDestinatario(avviso('a', 'NON_RIUSCITO'));
    assert.equal(voce.textContent, 'Email: Non inviato');
    assert.equal(voce.dataset.tono, 'errore');
});

test('il riepilogo conta gli avvisi, prima quelli non inviati; il pulsante compare solo se ce ne sono', async t => {
    prepara(t, () => Response.json([avviso('a', 'INVIATO'), avviso('b', 'NON_RIUSCITO'), avviso('c', 'INVIATO'), avviso('d', 'DESTINATARIO_NON_ATTIVO')]));
    const controllo = avvisiEmail('com 1', { aperto: () => true });
    const { riepilogo, nota, ripeti } = parti(controllo);
    assert.equal(ripeti.hidden, true);

    await controllo.carica();

    assert.deepEqual(riepilogo.children.map(c => c.textContent), ['1 non inviato', '2 inviati', '1 account non attivo']);
    assert.equal(nota.hidden, false);
    assert.equal(ripeti.hidden, false);
    assert.equal(controllo.avvisoDi('b').stato, 'NON_RIUSCITO');
});

test('senza avvisi o con un errore la sezione lo dice e non offre la ripetizione', async t => {
    let risposta = Response.json([]);
    const { chiamate } = prepara(t, () => risposta);
    const controllo = avvisiEmail('c', { aperto: () => true });
    await controllo.carica();
    assert.equal(parti(controllo).riepilogo.textContent, 'Nessun avviso email per questa comunicazione.');
    assert.equal(parti(controllo).ripeti.hidden, true);
    assert.equal(parti(controllo).nota.hidden, true);
    assert.equal(chiamate[0].url, '/api/comunicazioni/c/avvisi-email');

    risposta = new Response(null, { status: 404 });
    await controllo.carica();
    assert.equal(parti(controllo).riepilogo.textContent, 'Stato degli avvisi non disponibile.');
    assert.equal(controllo.avvisoDi('a'), undefined);
});

test('riprovare rimette in coda, mostra quanti e ridisegna i destinatari; il focus non si perde', async t => {
    const risposte = [
        Response.json([avviso('a', 'NON_RIUSCITO'), avviso('b', 'NON_RIUSCITO')]),
        Response.json({ rimessiInCoda: 2, avvisi: [avviso('a', 'INVIATO', 2), avviso('b', 'INVIATO', 2)] }),
    ];
    const { chiamate, documento } = prepara(t, () => risposte.shift());
    const controllo = avvisiEmail('c', { aperto: () => true });
    let ridisegni = 0;
    controllo.alCambio = () => ridisegni++;
    await controllo.carica();
    const { ripeti, esito, riepilogo } = parti(controllo);

    await ripeti.dispatch('click');

    assert.deepEqual(chiamate.filter(c => c.metodo === 'POST').map(c => c.url), ['/api/comunicazioni/c/avvisi-email/ripetizione']);
    assert.equal(esito.textContent, '2 avvisi rimessi in coda.');
    assert.equal(ridisegni, 1);
    assert.deepEqual(riepilogo.children.map(c => c.textContent), ['2 inviati']);
    assert.equal(ripeti.hidden, true);
    assert.equal(ripeti.disabled, false);
    assert.equal(documento.activeElement, esito);
});

test('una ripetizione senza avvisi da ripetere o rifiutata lo dice e lascia riprovare', async t => {
    const risposte = [
        Response.json([avviso('a', 'NON_RIUSCITO')]),
        Response.json({ rimessiInCoda: 0, avvisi: [avviso('a', 'NON_RIUSCITO')] }),
        Response.json({ codice: 'NOT_FOUND', messaggio: 'Comunicazione o allegato non trovati', campi: {} }, { status: 404 })
    ];
    prepara(t, () => risposte.shift());
    const controllo = avvisiEmail('c', { aperto: () => true });
    await controllo.carica();
    const { ripeti, esito } = parti(controllo);

    await ripeti.dispatch('click');
    assert.equal(esito.textContent, 'Nessun avviso da ripetere.');

    await ripeti.dispatch('click');
    assert.ok(esito.classList.contains('picus-errore'));
    assert.ok(esito.textContent.length > 0);
    assert.equal(ripeti.disabled, false);
});

test('gli avvisi in coda si rileggono solo finché la comunicazione è aperta', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    let aperta = true;
    const risposte = [Response.json([avviso('a', 'IN_CODA', 0)]), Response.json([avviso('a', 'INVIATO')])];
    const { chiamate } = prepara(t, () => risposte.shift() ?? Response.json([avviso('a', 'IN_CODA', 0)]));
    const controllo = avvisiEmail('c', { aperto: () => aperta });
    let ridisegni = 0;
    controllo.alCambio = () => ridisegni++;
    await controllo.carica();

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(chiamate.length, 2);
    assert.equal(ridisegni, 1);
    assert.equal(controllo.avvisoDi('a').stato, 'INVIATO');

    // Ancora in coda ma la comunicazione è stata chiusa: nessuna nuova lettura.
    risposte.push(Response.json([avviso('a', 'IN_CODA', 0)]));
    await controllo.carica();
    aperta = false;
    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(chiamate.length, 3);
});

test('dopo le letture rapide gli avvisi ancora in coda si rileggono ogni minuto, fino al loro esito', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const risposte = [];
    const { chiamate } = prepara(t, () => risposte.shift() ?? Response.json([avviso('a', 'IN_CODA', 1)]));
    const controllo = avvisiEmail('c', { aperto: () => true });
    const avanza = async ms => {
        t.mock.timers.tick(ms);
        await new Promise(setImmediate);
    };
    await controllo.carica();
    for (let i = 0; i < 5; i++) await avanza(4000);
    assert.equal(chiamate.length, 6, 'prima lettura e cinque letture rapide');

    await avanza(4000);
    assert.equal(chiamate.length, 6, 'dopo le letture rapide non si rilegge ogni quattro secondi');
    await avanza(56_000);
    assert.equal(chiamate.length, 7, 'un minuto dopo l’ultima lettura si rilegge');
    assert.equal(controllo.avvisoDi('a').stato, 'IN_CODA');

    risposte.push(Response.json([avviso('a', 'NON_RIUSCITO', 3)]));
    await avanza(60_000);
    assert.equal(chiamate.length, 8);
    assert.equal(controllo.avvisoDi('a').stato, 'NON_RIUSCITO');
    assert.equal(parti(controllo).ripeti.hidden, false, 'il comando di ripetizione compare senza riaprire la comunicazione');

    await avanza(60_000);
    assert.equal(chiamate.length, 8, 'senza avvisi in coda le letture si fermano');
});

test('una lettura non riuscita conserva gli ultimi esiti e il giro successivo riprova', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const risposte = [
        Response.json([avviso('a', 'IN_CODA', 1)]),
        Response.json({ codice: 'SERVICE_UNAVAILABLE' }, { status: 503 }),
        Response.json([avviso('a', 'NON_RIUSCITO', 3)])
    ];
    const { chiamate } = prepara(t, () => risposte.shift() ?? Response.json([avviso('a', 'NON_RIUSCITO', 3)]));
    const controllo = avvisiEmail('c', { aperto: () => true });
    let ridisegni = 0;
    controllo.alCambio = () => ridisegni++;
    await controllo.carica();

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(chiamate.length, 2);
    assert.equal(controllo.avvisoDi('a').stato, 'IN_CODA', 'gli ultimi esiti restano');
    assert.equal(parti(controllo).riepilogo.textContent, '1 in invio');
    assert.equal(ridisegni, 0);

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(chiamate.length, 3);
    assert.equal(controllo.avvisoDi('a').stato, 'NON_RIUSCITO');
    assert.equal(parti(controllo).ripeti.hidden, false, 'il comando di ripetizione compare senza riaprire la comunicazione');
    assert.equal(ridisegni, 1);
});

test('una comunicazione chiusa durante la lettura non si aggiorna e non si rilegge più', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    let aperta = true;
    const { chiamate } = prepara(t, () => {
        // La comunicazione si chiude mentre la risposta è in viaggio.
        if (chiamate.length > 1) aperta = false;
        return Response.json([avviso('a', 'IN_CODA', 1)]);
    });
    const controllo = avvisiEmail('c', { aperto: () => aperta });
    let ridisegni = 0;
    controllo.alCambio = () => ridisegni++;
    await controllo.carica();

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(chiamate.length, 2);
    assert.equal(ridisegni, 0);
    t.mock.timers.tick(60_000);
    await new Promise(setImmediate);
    assert.equal(chiamate.length, 2, 'nessuna nuova lettura dopo la chiusura');
});

/** Nodo che sa se è ancora nella pagina: come nel browser, replaceChildren stacca i figli precedenti. */
class NodoDiPagina extends NodoFinto {
    replaceChildren(...nodi) {
        for (const figlio of this.children) figlio.parentElement = null;
        super.replaceChildren(...nodi);
    }

    get isConnected() {
        let nodo = this;
        while (nodo.parentElement) nodo = nodo.parentElement;
        return nodo.pagina === true;
    }
}

test('cambiando pagina, la comunicazione aperta con avvisi in coda non si rilegge più, neanche dopo un errore', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const comunicazione = id => ({ id, titolo: 'Avviso ' + id, contenuto: 'Testo sintetico', destinatariTipo: 'GRUPPO_OPT',
        inviataIl: '2026-12-05T08:00:00Z', allegati: [] });
    let avvisiInErrore = false;
    const { chiamate, documento } = prepara(t, url => {
        if (url.startsWith('/api/comunicazioni/inviate?')) {
            const pagina = Number(new URLSearchParams(url.split('?')[1]).get('pagina'));
            return Response.json({ elementi: [comunicazione(pagina ? 'b' : 'a')], pagina, dimensione: 1, totale: 2 });
        }
        if (url.endsWith('/riscontri')) return Response.json([{ destinatarioId: 'x', nomeVisualizzato: 'OPT X', confermataIl: null }]);
        if (url.endsWith('/avvisi-email')) {
            return avvisiInErrore ? Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 })
                : Response.json([avviso('x', 'IN_CODA', 1)]);
        }
        throw new Error('URL imprevisto: ' + url);
    });
    documento.createElement = tag => new NodoDiPagina(tag);
    const option = Object.getOwnPropertyDescriptor(globalThis, 'Option');
    globalThis.Option = function Option(testo, valore) { return Object.assign(new NodoDiPagina('option'), { _testo: testo, value: valore }); };
    t.after(() => (option ? Object.defineProperty(globalThis, 'Option', option) : delete globalThis.Option));
    const { ElencoComunicazioni } = await import('../../main/resources/static/js/elenco-comunicazioni.js');
    const contenitore = Object.assign(new NodoDiPagina('section'), { id: 'comunicazioni-elenco', pagina: true });
    const elenco = new ElencoComunicazioni(contenitore, { banco: true, avvisiEmail: true });
    await elenco.carica();

    const apri = contenitore.querySelector('.riga-toggle');
    await apri.dispatch('click');
    const lettureAvvisi = () => chiamate.filter(({ url }) => url === '/api/comunicazioni/a/avvisi-email').length;
    assert.equal(lettureAvvisi(), 1);

    // Una lettura non riuscita ripianifica, poi il Banco passa alla pagina successiva con la scheda ancora aperta.
    avvisiInErrore = true;
    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(lettureAvvisi(), 2);
    await elenco.vaiA(1);
    assert.equal(contenitore.querySelector('.riga-toggle').getAttribute('aria-controls'), 'message-details-b');

    avvisiInErrore = false;
    t.mock.timers.tick(60_000);
    await new Promise(setImmediate);
    assert.equal(lettureAvvisi(), 2, 'la scheda tolta dalla pagina non rilegge gli avvisi');
});

test('una lettura partita prima della ripetizione non ne sovrascrive l’esito e le letture continuano fino al nuovo esito', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    let rispondiVecchia;
    const letture = [
        () => Response.json([avviso('a', 'IN_CODA', 1), avviso('b', 'NON_RIUSCITO', 3)]),
        // La lettura del polling vede entrambi non riusciti e resta in volo mentre il Banco ripete l'invio.
        () => new Promise(risolvi => {
            rispondiVecchia = () => risolvi(Response.json([avviso('a', 'NON_RIUSCITO', 3), avviso('b', 'NON_RIUSCITO', 3)]));
        }),
        () => Response.json([avviso('a', 'INVIATO', 4), avviso('b', 'INVIATO', 4)])
    ];
    const { chiamate } = prepara(t, (url, opzioni) => opzioni.method === 'POST'
        ? Response.json({ rimessiInCoda: 2, avvisi: [avviso('a', 'IN_CODA', 3), avviso('b', 'IN_CODA', 3)] })
        : letture.shift()());
    const controllo = avvisiEmail('c', { aperto: () => true });
    let ridisegni = 0;
    controllo.alCambio = () => ridisegni++;
    await controllo.carica();
    const { riepilogo, ripeti, esito } = parti(controllo);

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(typeof rispondiVecchia, 'function', 'la lettura del polling è partita');

    await ripeti.dispatch('click');
    assert.equal(esito.textContent, '2 avvisi rimessi in coda.');
    assert.deepEqual(riepilogo.children.map(c => c.textContent), ['2 in invio']);

    rispondiVecchia();
    await new Promise(setImmediate);
    assert.deepEqual(riepilogo.children.map(c => c.textContent), ['2 in invio'], 'la risposta vecchia si scarta');
    assert.equal(ripeti.hidden, true);
    assert.equal(controllo.avvisoDi('a').stato, 'IN_CODA');
    assert.equal(ridisegni, 1);

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.deepEqual(riepilogo.children.map(c => c.textContent), ['2 inviati'], 'le letture continuano fino al nuovo esito');
    assert.equal(ridisegni, 2);
    assert.equal(chiamate.filter(({ url }) => url === '/api/comunicazioni/c/avvisi-email').length, 3);
});

test('se la ripetizione non riesce, vale la lettura già partita e gli avvisi in coda si rileggono ancora', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    let rispondiInVolo;
    const letture = [
        () => Response.json([avviso('a', 'IN_CODA', 1), avviso('b', 'NON_RIUSCITO', 3)]),
        () => new Promise(risolvi => {
            rispondiInVolo = () => risolvi(Response.json([avviso('a', 'IN_CODA', 2), avviso('b', 'NON_RIUSCITO', 3)]));
        }),
        () => Response.json([avviso('a', 'INVIATO', 3), avviso('b', 'NON_RIUSCITO', 3)])
    ];
    prepara(t, (url, opzioni) => opzioni.method === 'POST'
        ? Response.json({ codice: 'SERVICE_UNAVAILABLE', messaggio: 'Servizio non disponibile', campi: {} }, { status: 503 })
        : letture.shift()());
    const controllo = avvisiEmail('c', { aperto: () => true });
    await controllo.carica();
    const { riepilogo, ripeti, esito } = parti(controllo);

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    await ripeti.dispatch('click');
    assert.ok(esito.classList.contains('picus-errore'));

    rispondiInVolo();
    await new Promise(setImmediate);
    assert.equal(controllo.avvisoDi('a').tentativi, 2, 'la lettura in volo si mostra');

    t.mock.timers.tick(4000);
    await new Promise(setImmediate);
    assert.equal(controllo.avvisoDi('a').stato, 'INVIATO', 'le letture continuano');
    assert.deepEqual(riepilogo.children.map(c => c.textContent), ['1 non inviato', '1 inviato']);
    assert.equal(ripeti.hidden, false);
});
