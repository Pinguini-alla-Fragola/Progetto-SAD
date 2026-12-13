/**
 * Scheda «Assistenti AI» delle impostazioni del Banco: una levetta per ruolo, che si legge quando la scheda si vede e
 * si cambia senza dialog, e i domini ammessi, con il campo controllato prima dell'invio, gli errori del server sul
 * campo e «Togli» che chiede conferma.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import {
    RUOLI_ASSISTENTI, descriviDominio, descriviRuoloAssistenti, initAssistentiBanco
} from '../../main/resources/static/js/impostazioni-assistenti.js';

const BASE = '/api/assistenti/impostazioni';

/** Nodo che risale ai genitori con closest, come nel browser. */
class Nodo extends NodoFinto {
    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }
}

const nodo = (tag, id, campi = {}) => Object.assign(new Nodo(tag, { id }), campi);

/** Server delle impostazioni: tre ruoli spenti e i domini ammessi. */
function server({ domini = [] } = {}) {
    const ruoli = Object.fromEntries(RUOLI_ASSISTENTI.map(([ruolo]) =>
        [ruolo, { ruolo, attivi: false, versioneRecord: 0, aggiornataIl: null }]));
    const stato = { ruoli, domini: [...domini], rifiutaDominio: null };
    const rispondi = (metodo, url, corpo) => {
        const ruolo = url.match(/\/ruoli\/(\w+)$/)?.[1];
        if (ruolo && metodo === 'GET') return Response.json(ruoli[ruolo]);
        if (ruolo && metodo === 'PUT') {
            Object.assign(ruoli[ruolo], { attivi: corpo.attivi, versioneRecord: ruoli[ruolo].versioneRecord + 1,
                aggiornataIl: '2026-12-13T08:00:00Z' });
            return Response.json(ruoli[ruolo]);
        }
        if (url === `${BASE}/domini` && metodo === 'GET') return Response.json(stato.domini);
        if (url === `${BASE}/domini` && metodo === 'POST') {
            if (stato.rifiutaDominio) {
                return Response.json({ messaggio: 'Controlla l\'impostazione', campi: { dominio: stato.rifiutaDominio } },
                    { status: 400 });
            }
            stato.domini.push({ host: corpo.dominio, aggiuntoIl: '2026-12-13T08:00:00Z' });
            return Response.json(stato.domini);
        }
        const host = decodeURIComponent(url.slice(`${BASE}/domini/`.length));
        stato.domini = stato.domini.filter(dominio => dominio.host !== host);
        return Response.json(stato.domini);
    };
    return { stato, rispondi };
}

function pagina(t, srv, { conferma = true } = {}) {
    const chiamate = [];
    const domande = [];
    const sezione = nodo('section', 'impostazioni');
    const pannello = nodo('section', 'impostazioni-assistenti', { hidden: true });
    pannello.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const nodi = [pannello, nodo('p', 'assistenti-esito')];
    for (const [, suffisso] of RUOLI_ASSISTENTI) {
        const leva = nodo('button', `leva-assistenti-${suffisso}`, { disabled: true });
        leva.setAttribute('aria-checked', 'false');
        nodi.push(leva, nodo('p', `stato-assistenti-${suffisso}`),
            nodo('button', `riprova-assistenti-${suffisso}`, { hidden: true }));
    }
    const elenco = nodo('ul', 'domini-assistenti');
    elenco.setAttribute('aria-busy', 'true');
    const etichetta = nodo('label');
    const campo = nodo('input', null, { name: 'dominio' });
    etichetta.append(campo);
    const invio = nodo('button');
    invio.setAttribute('type', 'submit');
    const modulo = nodo('form', 'modulo-dominio-assistenti');
    modulo.append(etichetta, invio);
    modulo.elements = { namedItem: nome => (nome === 'dominio' ? campo : null) };
    modulo.reset = () => { campo.value = ''; };
    nodi.push(elenco, modulo, nodo('p', 'domini-assistenti-vuoto', { hidden: true }),
        nodo('p', 'domini-assistenti-esito'), nodo('button', 'riprova-domini-assistenti', { hidden: true }));
    const perId = new Map(nodi.map(n => [n.id, n]));
    const documento = conEventi({
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new Nodo(tag),
        createTextNode: testo => String(testo),
        body: new Nodo('body'),
        activeElement: null
    });
    sostituisciGlobali(t, {
        document: documento,
        fetch: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return srv.rispondi(metodo, url, corpo);
        }
    });
    const byId = id => perId.get(id);
    const attendi = () => attendiGiri(5);
    return {
        byId, elenco, campo, modulo, chiamate, domande,
        avvia: () => initAssistentiBanco({
            segui: () => () => {},
            conferma: async domanda => { domande.push(domanda); return conferma; }
        }),
        mostraScheda: async () => {
            pannello.hidden = false;
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello }, documento);
            await attendi();
        },
        clic: async pulsante => {
            await pulsante.dispatch('click', { target: pulsante });
            await attendi();
        },
        clicNellElenco: async pulsante => {
            await elenco.dispatch('click', { target: pulsante });
            await attendi();
        },
        invia: async valore => {
            campo.value = valore;
            await modulo.dispatch('submit');
            await attendi();
        }
    };
}

test('stato sotto ogni ruolo e sotto ogni dominio', () => {
    assert.equal(descriviRuoloAssistenti({ attivi: false, aggiornataIl: null }), 'Spenti finché non li accendi');
    assert.equal(descriviRuoloAssistenti({ attivi: true, aggiornataIl: '2026-12-13T08:00:00Z' }),
        'Accesi dal 13 dic 2026, 09:00');
    assert.equal(descriviRuoloAssistenti({ attivi: false, aggiornataIl: '2026-12-13T08:00:00Z' }),
        'Spenti dal 13 dic 2026, 09:00');
    assert.equal(descriviDominio({ aggiuntoIl: '2026-12-13T08:00:00Z' }), 'Ammesso dal 13 dic 2026, 09:00');
});

test('la scheda legge i tre ruoli e i domini solo quando si vede', async t => {
    const p = pagina(t, server());
    await p.avvia();
    assert.deepEqual(p.chiamate, []);

    await p.mostraScheda();
    assert.deepEqual(p.chiamate.map(({ url }) => url).sort(), [
        `${BASE}/domini`, `${BASE}/ruoli/BANCO`, `${BASE}/ruoli/OPERATORE`, `${BASE}/ruoli/OPT`]);
    for (const [, suffisso] of RUOLI_ASSISTENTI) {
        assert.equal(p.byId(`leva-assistenti-${suffisso}`).disabled, false);
        assert.equal(p.byId(`leva-assistenti-${suffisso}`).getAttribute('aria-checked'), 'false');
        assert.equal(p.byId(`stato-assistenti-${suffisso}`).textContent, 'Spenti finché non li accendi');
    }
    assert.equal(p.elenco.children.length, 0);
    assert.equal(p.elenco.hasAttribute('aria-busy'), false);
    assert.equal(p.byId('domini-assistenti-vuoto').hidden, false);
});

test('accendere un ruolo salva subito, senza dialog, solo quel ruolo', async t => {
    const p = pagina(t, server());
    await p.avvia();
    await p.mostraScheda();

    await p.clic(p.byId('leva-assistenti-opt'));
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'PUT', url: `${BASE}/ruoli/OPT`,
        corpo: { attivi: true, versioneRecord: 0 } });
    assert.deepEqual(p.domande, []);
    assert.equal(p.byId('leva-assistenti-opt').getAttribute('aria-checked'), 'true');
    assert.equal(p.byId('stato-assistenti-opt').textContent, 'Accesi dal 13 dic 2026, 09:00');
    assert.equal(p.byId('stato-assistenti-opt').dataset.tono, 'ok');
    assert.equal(p.byId('leva-assistenti-banco').getAttribute('aria-checked'), 'false');
});

test('un dominio vuoto si segnala sul campo senza chiamare il server', async t => {
    const p = pagina(t, server());
    await p.avvia();
    await p.mostraScheda();
    const prima = p.chiamate.length;

    await p.invia('   ');
    assert.equal(p.chiamate.length, prima);
    assert.equal(p.campo.getAttribute('aria-invalid'), 'true');
    assert.match(p.campo.parentElement.textContent, /Scrivi il dominio/);
});

test('aggiungere un dominio ridisegna l’elenco con la risposta e svuota il campo', async t => {
    const p = pagina(t, server());
    await p.avvia();
    await p.mostraScheda();

    await p.invia(' assistente.example ');
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'POST', url: `${BASE}/domini`, corpo: { dominio: 'assistente.example' } });
    assert.equal(p.elenco.children.length, 1);
    assert.match(p.elenco.children[0].textContent, /assistente\.example/);
    assert.match(p.elenco.children[0].textContent, /Ammesso dal 13 dic 2026/);
    assert.equal(p.byId('domini-assistenti-vuoto').hidden, true);
    assert.equal(p.byId('domini-assistenti-esito').textContent, 'assistente.example è ammesso.');
    assert.equal(p.campo.value, '');
});

test('un dominio che il server rifiuta mostra il suo messaggio sul campo', async t => {
    const srv = server();
    srv.stato.rifiutaDominio = 'Scrivi solo il dominio, per esempio assistente.example.';
    const p = pagina(t, srv);
    await p.avvia();
    await p.mostraScheda();

    await p.invia('https://assistente.example/percorso');
    assert.equal(p.campo.getAttribute('aria-invalid'), 'true');
    assert.match(p.campo.parentElement.textContent, /Scrivi solo il dominio/);
    assert.equal(p.campo.value, 'https://assistente.example/percorso', 'il testo resta da correggere');
});

test('«Togli» chiede conferma; confermato, il dominio sparisce', async t => {
    const domini = [{ host: 'assistente.example', aggiuntoIl: '2026-12-12T08:00:00Z' }];
    const rinuncia = pagina(t, server({ domini }), { conferma: false });
    await rinuncia.avvia();
    await rinuncia.mostraScheda();
    const togli = rinuncia.elenco.querySelector('[data-togli-dominio]');
    await rinuncia.clicNellElenco(togli);
    assert.equal(rinuncia.domande[0].titolo, 'Togliere assistente.example?');
    assert.equal(rinuncia.domande[0].pericolo, true);
    assert.equal(rinuncia.chiamate.filter(({ metodo }) => metodo === 'DELETE').length, 0);
});

test('confermato «Togli», il server riceve il dominio e l’elenco si svuota', async t => {
    const p = pagina(t, server({ domini: [{ host: 'assistente.example', aggiuntoIl: '2026-12-12T08:00:00Z' }] }));
    await p.avvia();
    await p.mostraScheda();

    await p.clicNellElenco(p.elenco.querySelector('[data-togli-dominio]'));
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'DELETE', url: `${BASE}/domini/assistente.example`, corpo: undefined });
    assert.equal(p.elenco.children.length, 0);
    assert.equal(p.byId('domini-assistenti-vuoto').hidden, false);
    assert.equal(p.byId('domini-assistenti-esito').textContent, 'assistente.example non è più ammesso.');
});
