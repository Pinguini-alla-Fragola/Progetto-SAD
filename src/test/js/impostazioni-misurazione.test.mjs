/**
 * Riga «Misurazione delle aperture delle email» (#262) nella scheda «Privacy dei dati» del Banco: lettura quando la
 * scheda si vede, avviso dei testi di prova, accensione subito, spegnimento con conferma, conflitto con un altro
 * account ed errore di lettura con «Riprova».
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, prossimoGiro, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { descriviMisurazione, initMisurazioneBanco } from '../../main/resources/static/js/impostazioni-misurazione.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const ENDPOINT = '/api/comunicazioni/misurazione-aperture';

const nodo = (tag, id, campi = {}) => Object.assign(new NodoFinto(tag, { id }), campi);

function serverMisurazione(iniziale = {}) {
    const stato = { attiva: false, versioneRecord: 2, aggiornataIl: null, testiDiProva: true, ...iniziale };
    const risposte = { lettura: null };
    const rispondi = (metodo, corpo) => {
        if (metodo === 'GET') return risposte.lettura?.() ?? Response.json({ ...stato });
        if (corpo.versioneRecord !== stato.versioneRecord) {
            return Response.json({ codice: 'CONFLICT', messaggio: 'Impostazione modificata' }, { status: 409 });
        }
        Object.assign(stato, { attiva: corpo.attiva, versioneRecord: stato.versioneRecord + 1,
            aggiornataIl: '2026-12-12T09:15:00Z' });
        return Response.json({ ...stato });
    };
    return { stato, risposte, rispondi };
}

function paginaMisurazione(t, server, { visibile = true } = {}) {
    const chiamate = [];
    const sezione = nodo('section', 'impostazioni');
    const nodi = {
        scheda: nodo('div', 'impostazioni-privacy', { hidden: !visibile }),
        riga: nodo('div', 'riga-misurazione'),
        leva: nodo('button', 'leva-misurazione', { disabled: true }),
        stato: nodo('p', 'stato-misurazione'),
        prova: nodo('p', 'prova-misurazione', { hidden: true }),
        riprova: nodo('button', 'riprova-misurazione', { hidden: true }),
        esito: nodo('p', 'misurazione-esito')
    };
    nodi.leva.setAttribute('aria-checked', 'false');
    nodi.riga.closest = selettore => (selettore === '[role="tabpanel"]' ? nodi.scheda : null);
    nodi.scheda.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const perId = new Map(Object.values(nodi).map(n => [n.id, n]));
    const documento = conEventi({
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        body: new NodoFinto('body'),
        activeElement: null
    });
    sostituisciGlobali(t, {
        document: documento,
        fetch: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return server.rispondi(metodo, corpo);
        }
    });
    const attendi = () => attendiGiri(3);
    const clic = async (pulsante, risposta) => {
        const azione = pulsante.dispatch('click');
        await prossimoGiro();
        if (risposta) {
            const dialog = documento._dialog;
            assert.ok(dialog?.open, 'si apre il dialog di conferma');
            dialog.returnValue = risposta;
            await dialog.dispatch('close');
        }
        await azione;
        await attendi();
    };
    return {
        ...nodi, chiamate, documento, clic, attendi,
        avvia: async () => {
            await initMisurazioneBanco({ segui: () => () => {} });
            await attendi();
        },
        mostraScheda: async () => {
            nodi.scheda.hidden = false;
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: nodi.scheda }, documento);
            await attendi();
        },
        put: () => chiamate.filter(({ metodo }) => metodo === 'PUT')
    };
}

test('descrive da quando vale la scelta, solo se il Banco l’ha cambiata', () => {
    assert.deepEqual(descriviMisurazione({ attiva: false, aggiornataIl: null }), { testo: '', tono: '' });
    assert.deepEqual(descriviMisurazione({ attiva: true, aggiornataIl: '2026-12-12T09:15:00Z' }),
        { testo: 'Attiva dal 12 dic 2026, 10:15', tono: 'ok' });
    assert.deepEqual(descriviMisurazione({ attiva: false, aggiornataIl: '2026-12-12T09:15:00Z' }),
        { testo: 'Spenta dal 12 dic 2026, 10:15', tono: '' });
});

test('si legge quando la scheda si vede e avvisa che i testi sono ancora di prova', async t => {
    const pagina = paginaMisurazione(t, serverMisurazione(), { visibile: false });
    await pagina.avvia();
    assert.deepEqual(pagina.chiamate, [], 'finché la scheda è nascosta non si legge nulla');

    await pagina.mostraScheda();
    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', ENDPOINT]]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.prova.hidden, false);
    assert.equal(pagina.stato.textContent, '');
});

test('con i testi approvati l’avviso di prova resta nascosto', async t => {
    const pagina = paginaMisurazione(t, serverMisurazione({ testiDiProva: false }));
    await pagina.avvia();
    assert.equal(pagina.prova.hidden, true);
});

test('accendere non chiede conferma e invia la revisione letta', async t => {
    const server = serverMisurazione();
    const pagina = paginaMisurazione(t, server);
    await pagina.avvia();

    await pagina.clic(pagina.leva);

    assert.equal(pagina.documento._dialog, undefined, 'nessun dialog per accendere');
    assert.deepEqual(pagina.put(), [{ metodo: 'PUT', url: ENDPOINT, corpo: { attiva: true, versioneRecord: 2 } }]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.leva.getAttribute('aria-busy'), null);
    assert.equal(pagina.stato.textContent, 'Attiva dal 12 dic 2026, 10:15');
    assert.equal(pagina.stato.dataset.tono, 'ok');
});

test('spegnere chiede conferma: annullando non cambia nulla, confermando salva', async t => {
    const server = serverMisurazione({ attiva: true, versioneRecord: 5, aggiornataIl: '2026-12-10T08:00:00Z' });
    const pagina = paginaMisurazione(t, server);
    await pagina.avvia();

    await pagina.clic(pagina.leva, 'annulla');
    assert.deepEqual(pagina.put(), []);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    const dialogo = pagina.documento._dialog;
    assert.equal(dialogo.querySelector('#' + dialogo.getAttribute('aria-labelledby')).textContent,
        'Spegnere la misurazione delle aperture?');
    assert.deepEqual(dialogo.querySelectorAll('button').map(b => [b.textContent, b.className]),
        [['Indietro', 'btn btn-secondary'], ['Spegni', 'btn btn-danger']]);

    await pagina.clic(pagina.leva, 'conferma');
    assert.deepEqual(pagina.put(), [{ metodo: 'PUT', url: ENDPOINT, corpo: { attiva: false, versioneRecord: 5 } }]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.stato.textContent, 'Spenta dal 12 dic 2026, 10:15');
    assert.equal(pagina.stato.dataset.tono, undefined);
});

test('se un altro account l’ha cambiata nel frattempo rilegge e lo dice', async t => {
    const server = serverMisurazione();
    const pagina = paginaMisurazione(t, server);
    await pagina.avvia();
    Object.assign(server.stato, { attiva: true, versioneRecord: 3, aggiornataIl: '2026-12-12T09:00:00Z' });

    await pagina.clic(pagina.leva);

    assert.equal(server.stato.versioneRecord, 3, 'il salvataggio in conflitto non cambia nulla');
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.match(pagina.esito.textContent, /^Un altro account del Banco ha cambiato la misurazione/);
});

test('se la lettura non riesce mostra l’errore e «Riprova» rilegge', async t => {
    const server = serverMisurazione();
    server.risposte.lettura = () => Response.json({ codice: 'INTERNAL_SERVER_ERROR', messaggio: 'Servizio non disponibile' },
        { status: 500 });
    const pagina = paginaMisurazione(t, server);
    await pagina.avvia();
    assert.equal(pagina.leva.hidden, true);
    assert.equal(pagina.riprova.hidden, false);
    assert.notEqual(pagina.esito.textContent, '');

    server.risposte.lettura = null;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.leva.hidden, false);
    assert.equal(pagina.riprova.hidden, true);
    assert.equal(pagina.esito.textContent, '');
});
