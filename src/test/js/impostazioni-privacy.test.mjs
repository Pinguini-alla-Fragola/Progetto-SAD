/**
 * Impostazione «Privacy dei dati» del Banco: lettura alla prima apertura della scheda, avviso con il servizio non
 * disponibile, attivazione diretta, disattivazione con conferma, conflitto con un altro account ed errori.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { initPrivacyBanco } from '../../main/resources/static/js/impostazioni-privacy.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const ENDPOINT = '/api/richieste/privacy';

const nodo = (tag, id, campi = {}) => Object.assign(new NodoFinto(tag, { id }), campi);

/** Server con una sola impostazione, che il test può cambiare «da un altro account». */
function serverPrivacy(iniziale = {}) {
    const stato = {
        oscuramentoAttivo: true, servizioDisponibile: true, versioneRecord: 3,
        aggiornataIl: '2026-12-05T09:30:00Z', ...iniziale
    };
    const risposte = { lettura: null, salvataggio: null };
    const rispondi = (metodo, corpo) => {
        if (metodo === 'GET') return risposte.lettura?.() ?? Response.json({ ...stato });
        const errore = risposte.salvataggio?.(corpo);
        if (errore) return errore;
        if (corpo.versioneRecord !== stato.versioneRecord) {
            return Response.json({ codice: 'CONFLICT', messaggio: 'Impostazione cambiata' }, { status: 409 });
        }
        Object.assign(stato, { oscuramentoAttivo: corpo.oscuramentoAttivo, versioneRecord: stato.versioneRecord + 1,
            aggiornataIl: '2026-12-05T11:15:00Z' });
        return Response.json({ ...stato });
    };
    return { stato, risposte, rispondi };
}

function paginaPrivacy(t, server, { visibile = false } = {}) {
    const chiamate = [];
    const ascoltatori = new Map();
    const nodi = {
        impostazioni: nodo('section', 'impostazioni'),
        pannello: nodo('section', 'impostazioni-privacy', { hidden: !visibile }),
        riquadro: nodo('div', 'riquadro-privacy'),
        titolo: nodo('strong', 'titolo-privacy'),
        stato: nodo('p', 'stato-privacy'),
        cambia: nodo('button', 'cambia-privacy', { hidden: true, className: 'btn btn-primary' }),
        riprova: nodo('button', 'riprova-privacy', { hidden: true }),
        esito: nodo('p', 'privacy-esito')
    };
    const perId = new Map(Object.values(nodi).map(n => [n.id, n]));
    const documento = {
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        body: new NodoFinto('body'),
        activeElement: null,
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        dispatchEvent: evento => { for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento); return true; }
    };
    const originali = Object.fromEntries(['document', 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return server.rispondi(metodo, corpo);
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    const mostraScheda = async () => {
        nodi.pannello.hidden = false;
        pubblica(EVENTI.SCHEDA_MOSTRATA, nodi.pannello, documento);
        await new Promise(setImmediate);
    };
    /** Clic sul pulsante; con un valore risponde al dialog di conferma che si apre. */
    const clic = async (pulsante, risposta) => {
        const azione = pulsante.dispatch('click');
        await new Promise(setImmediate);
        if (risposta) {
            const dialog = documento._dialog;
            assert.ok(dialog?.open, 'si apre il dialog di conferma');
            dialog.returnValue = risposta;
            await dialog.dispatch('close');
        }
        await azione;
    };
    return { ...nodi, chiamate, documento, mostraScheda, clic, avvia: () => initPrivacyBanco() };
}

test('la scheda si legge alla prima apertura e mostra l’oscuramento attivo', async t => {
    const pagina = paginaPrivacy(t, serverPrivacy());
    await pagina.avvia();
    assert.deepEqual(pagina.chiamate, [], 'finché la scheda è nascosta non si legge nulla');

    await pagina.mostraScheda();
    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', ENDPOINT]]);
    assert.equal(pagina.titolo.textContent, 'Oscuramento attivo');
    assert.equal(pagina.riquadro.dataset.stato, 'attivo');
    assert.match(pagina.stato.textContent, /^Le descrizioni delle nuove richieste si salvano con i dati personali oscurati\. Ultima modifica il .*2026.*\(ora di Roma\)\.$/);
    assert.equal(pagina.cambia.hidden, false);
    assert.equal(pagina.cambia.textContent, 'Disattiva l’oscuramento');
    assert.equal(pagina.cambia.className, 'btn btn-secondary');

    await pagina.mostraScheda();
    assert.equal(pagina.chiamate.length, 1, 'riaprire la scheda non rilegge');
});

test('se la scheda è già visibile all’avvio si legge subito', async t => {
    const pagina = paginaPrivacy(t, serverPrivacy(), { visibile: true });
    await pagina.avvia();
    assert.equal(pagina.chiamate.length, 1);
    assert.equal(pagina.titolo.textContent, 'Oscuramento attivo');
});

test('con il servizio non disponibile avvisa che le OPT inviano le richieste senza descrizione', async t => {
    const pagina = paginaPrivacy(t, serverPrivacy({ servizioDisponibile: false, aggiornataIl: null }));
    await pagina.avvia();
    await pagina.mostraScheda();
    assert.equal(pagina.titolo.textContent, 'Oscuramento attivo, servizio non disponibile');
    assert.equal(pagina.riquadro.dataset.stato, 'sospeso');
    assert.equal(pagina.stato.textContent, 'Il servizio che oscura i dati non risponde: finché non torna, '
        + 'le OPT inviano le richieste senza descrizione.');
    assert.equal(pagina.cambia.textContent, 'Disattiva l’oscuramento');
});

test('disattivare chiede conferma: annullando non cambia nulla, confermando salva con la versione letta', async t => {
    const server = serverPrivacy();
    const pagina = paginaPrivacy(t, server);
    await pagina.avvia();
    await pagina.mostraScheda();

    await pagina.clic(pagina.cambia, 'annulla');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 0);
    assert.equal(pagina.titolo.textContent, 'Oscuramento attivo');
    assert.equal(pagina.cambia.disabled, false);
    assert.match(pagina.documento._dialog.querySelector('#testo-conferma-presa').textContent, /Quelle già salvate restano oscurate/);

    await pagina.clic(pagina.cambia, 'conferma');
    const salvataggi = pagina.chiamate.filter(({ metodo }) => metodo === 'PUT');
    assert.deepEqual(salvataggi, [{ metodo: 'PUT', url: ENDPOINT, corpo: { oscuramentoAttivo: false, versioneRecord: 3 } }]);
    assert.equal(server.stato.oscuramentoAttivo, false);
    assert.equal(pagina.titolo.textContent, 'Oscuramento disattivato');
    assert.equal(pagina.riquadro.dataset.stato, 'disattivo');
    assert.match(pagina.stato.textContent, /^Le descrizioni delle nuove richieste si salvano come le scrivono le OPT\. Ultima modifica il /);
    assert.equal(pagina.cambia.textContent, 'Attiva l’oscuramento');
    assert.equal(pagina.cambia.className, 'btn btn-primary');
    assert.equal(pagina.cambia.disabled, false);
    assert.equal(pagina.esito.textContent, 'Oscuramento disattivato.');
});

test('attivare non chiede conferma e invia la versione letta', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false, versioneRecord: 8 });
    const pagina = paginaPrivacy(t, server);
    await pagina.avvia();
    await pagina.mostraScheda();
    assert.equal(pagina.riquadro.dataset.stato, 'disattivo');

    await pagina.clic(pagina.cambia);
    assert.equal(pagina.documento._dialog, undefined, 'nessun dialog per attivare');
    assert.deepEqual(pagina.chiamate.at(-1), { metodo: 'PUT', url: ENDPOINT, corpo: { oscuramentoAttivo: true, versioneRecord: 8 } });
    assert.equal(pagina.titolo.textContent, 'Oscuramento attivo');
    assert.equal(pagina.esito.textContent, 'Oscuramento attivato.');
});

test('se un altro account l’ha cambiata nel frattempo rilegge e mostra l’impostazione in vigore', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    const pagina = paginaPrivacy(t, server);
    await pagina.avvia();
    await pagina.mostraScheda();
    // Un altro account del Banco attiva l'oscuramento dopo la lettura.
    Object.assign(server.stato, { oscuramentoAttivo: true, versioneRecord: 4 });

    await pagina.clic(pagina.cambia);
    assert.deepEqual(pagina.chiamate.map(({ metodo }) => metodo), ['GET', 'PUT', 'GET']);
    assert.equal(pagina.titolo.textContent, 'Oscuramento attivo');
    assert.equal(pagina.cambia.textContent, 'Disattiva l’oscuramento');
    assert.match(pagina.esito.textContent, /^Un altro account del Banco ha cambiato l’impostazione nel frattempo/);

    // La scelta ripetuta parte dalla versione appena riletta.
    await pagina.clic(pagina.cambia, 'conferma');
    assert.deepEqual(pagina.chiamate.at(-1).corpo, { oscuramentoAttivo: false, versioneRecord: 4 });
    assert.equal(pagina.titolo.textContent, 'Oscuramento disattivato');
});

test('se dopo il conflitto la rilettura non riesce resta solo «Riprova il caricamento»', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    const pagina = paginaPrivacy(t, server);
    await pagina.avvia();
    await pagina.mostraScheda();
    server.stato.versioneRecord = 9;
    server.risposte.lettura = () => Response.json({ messaggio: 'Database non raggiungibile' }, { status: 500 });

    await pagina.clic(pagina.cambia);
    assert.match(pagina.esito.textContent, /^L’impostazione è cambiata nel frattempo e non si è potuta rileggere\. Database non raggiungibile$/);
    assert.equal(pagina.cambia.hidden, true);
    assert.equal(pagina.riprova.hidden, false);

    server.risposte.lettura = null;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.titolo.textContent, 'Oscuramento disattivato');
    assert.equal(pagina.cambia.hidden, false);
    assert.equal(pagina.riprova.hidden, true);
    assert.equal(pagina.esito.textContent, '');
});

test('una lettura non riuscita propone di riprovare', async t => {
    const server = serverPrivacy();
    server.risposte.lettura = () => Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503 });
    const pagina = paginaPrivacy(t, server);
    await pagina.avvia();
    await pagina.mostraScheda();
    assert.equal(pagina.esito.textContent, 'Servizio non disponibile');
    assert.equal(pagina.stato.textContent, '');
    assert.equal(pagina.cambia.hidden, true);
    assert.equal(pagina.riprova.hidden, false);

    server.risposte.lettura = null;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.titolo.textContent, 'Oscuramento attivo');
    assert.equal(pagina.chiamate.length, 2);
});

test('un salvataggio rifiutato lascia l’impostazione com’era e il pulsante usabile', async t => {
    const server = serverPrivacy({ oscuramentoAttivo: false });
    server.risposte.salvataggio = () => Response.json({ messaggio: 'Richiesta non valida', campi: {} }, { status: 400 });
    const pagina = paginaPrivacy(t, server);
    await pagina.avvia();
    await pagina.mostraScheda();

    await pagina.clic(pagina.cambia);
    assert.equal(pagina.esito.textContent, 'Richiesta non valida');
    assert.equal(pagina.titolo.textContent, 'Oscuramento disattivato');
    assert.equal(server.stato.oscuramentoAttivo, false);
    assert.equal(pagina.cambia.disabled, false);
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length, 1, 'nessuna rilettura fuori dal conflitto');
});
