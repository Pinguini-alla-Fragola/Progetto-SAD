/**
 * Preferenze sulle email nel profilo di OPT e operatori (#262): stato della misurazione, attiva senza scelte,
 * esclusione con conferma, riattivazione subito sull'informativa letta, informativa cambiata nel frattempo, Termini
 * accettati all'attivazione ed errore di lettura con «Riprova».
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, prossimoGiro, sostituisciGlobali } from './supporto/ambiente.mjs';
import { collegaPreferenzeEmail, CONSENSO_REGISTRATO, descriviConsenso, descriviTermini, ESCLUSIONE_REGISTRATA,
    INFORMATIVA_CAMBIATA } from '../../main/resources/static/js/preferenze-email.js';

const CONSENSI = '/api/account/consensi';
const SCELTA = '/api/account/consensi/misurazione';
const IN_VIGORE = 'prova-2026-12-12-2';
const SCELTA_IL = '2026-12-12T08:00:00Z';

const nodo = (tag, id, campi = {}) => Object.assign(new NodoFinto(tag, { id }), campi);

/** Senza argomenti l'account non ha mai scelto: la misurazione è attiva. */
function serverConsensi({ attiva = true, sceltaIl = null, termini = true } = {}) {
    const stato = {
        termini: { accettati: termini, versione: termini ? IN_VIGORE : null,
            sceltaIl: termini ? '2026-12-12T08:00:00Z' : null, versioneInVigore: IN_VIGORE, indirizzo: '/legale/termini' },
        misurazione: { attiva, consenso: attiva, versione: sceltaIl ? IN_VIGORE : null, sceltaIl,
            versioneInVigore: IN_VIGORE, indirizzo: '/legale/informativa' }
    };
    const risposte = { lettura: null, scelta: null };
    const rispondi = (metodo, corpo) => {
        if (metodo === 'GET') return risposte.lettura?.() ?? Response.json(structuredClone(stato));
        const rifiuto = risposte.scelta?.(corpo);
        if (rifiuto) return rifiuto;
        Object.assign(stato.misurazione, { attiva: corpo.consenso, consenso: corpo.consenso,
            versione: stato.misurazione.versioneInVigore, sceltaIl: '2026-12-12T10:30:00Z' });
        return Response.json(structuredClone(stato));
    };
    return { stato, risposte, rispondi };
}

function paginaProfilo(t, server) {
    const chiamate = [];
    const sezione = new NodoFinto('section', { id: 'preferenze-email' });
    sezione.setAttribute('data-preferenze-email', '');
    const collegamento = new NodoFinto('a');
    collegamento.textContent = 'Termini e condizioni';
    const nodi = {
        leva: nodo('button', 'leva-misurazione-account', { disabled: true }),
        stato: nodo('p', 'stato-misurazione-account'),
        riprova: nodo('button', 'riprova-misurazione-account', { hidden: true }),
        termini: nodo('p', 'termini-account'),
        esito: nodo('p', 'preferenze-email-esito')
    };
    nodi.termini.append(collegamento);
    nodi.leva.setAttribute('aria-checked', 'false');
    const perId = new Map(Object.values(nodi).map(n => [n.id, n]));
    const documento = {
        querySelector: selettore => (selettore === '[data-preferenze-email]' ? sezione : null),
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        body: new NodoFinto('body'),
        activeElement: null
    };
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
    return {
        ...nodi, collegamento, chiamate, documento,
        avvia: async () => {
            await collegaPreferenzeEmail(documento);
            await attendi();
        },
        clic: async (pulsante, risposta) => {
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
        },
        put: () => chiamate.filter(({ metodo }) => metodo === 'PUT')
    };
}

test('descrive la misurazione in modo neutro: attiva o esclusa, con la data dell’ultima scelta', () => {
    assert.deepEqual(descriviConsenso({ attiva: true, sceltaIl: null }), { testo: 'Attiva', tono: 'ok' });
    assert.deepEqual(descriviConsenso({ attiva: true, sceltaIl: SCELTA_IL }),
        { testo: 'Attiva dal 12 dic 2026, 09:00', tono: 'ok' }, 'casella lasciata spuntata o riattivazione');
    assert.deepEqual(descriviConsenso({ attiva: false, sceltaIl: SCELTA_IL }),
        { testo: 'Esclusa dal 12 dic 2026, 09:00', tono: '' });
    assert.deepEqual(descriviConsenso({ attiva: false, sceltaIl: null }), { testo: 'Esclusa', tono: '' });
});

test('i Termini mostrano versione e data solo se accettati', () => {
    assert.equal(descriviTermini({ accettati: true, versione: IN_VIGORE, sceltaIl: '2026-12-12T08:00:00Z' }),
        ' accettati il 12 dic 2026, 09:00, versione prova-2026-12-12-2.');
    assert.equal(descriviTermini({ accettati: false, versione: null, sceltaIl: null }), '');
});

test('senza la sezione nella pagina non legge nulla', () => {
    assert.equal(collegaPreferenzeEmail({ querySelector: () => null }), undefined);
});

test('legge le scelte: senza scelte interruttore acceso, Termini accettati accanto al collegamento', async t => {
    const pagina = paginaProfilo(t, serverConsensi());
    await pagina.avvia();

    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', CONSENSI]]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.leva.disabled, false);
    assert.equal(pagina.stato.textContent, 'Attiva');
    assert.equal(pagina.termini.children[0], pagina.collegamento, 'il collegamento ai Termini resta');
    assert.equal(pagina.termini.textContent,
        'Termini e condizioni accettati il 12 dic 2026, 09:00, versione prova-2026-12-12-2.');
});

test('dopo l’attivazione con la casella spuntata il profilo dice «Attiva» con la data, non «riattivata»', async t => {
    const pagina = paginaProfilo(t, serverConsensi({ attiva: true, sceltaIl: SCELTA_IL }));
    await pagina.avvia();

    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.stato.textContent, 'Attiva dal 12 dic 2026, 09:00');
    assert.equal(pagina.esito.textContent, '', '«Misurazione riattivata» solo dopo l’azione');
});

test('riattivare la misurazione non chiede conferma', async t => {
    const pagina = paginaProfilo(t, serverConsensi({ attiva: false, sceltaIl: SCELTA_IL }));
    await pagina.avvia();
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');

    await pagina.clic(pagina.leva);

    assert.equal(pagina.documento._dialog, undefined);
    assert.deepEqual(pagina.put(), [{ metodo: 'PUT', url: SCELTA, corpo: { consenso: true, versione: IN_VIGORE } }]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.leva.getAttribute('aria-busy'), null);
    assert.equal(pagina.stato.textContent, 'Attiva dal 12 dic 2026, 11:30');
    assert.equal(pagina.esito.textContent, CONSENSO_REGISTRATO);
    assert.match(CONSENSO_REGISTRATO,
        /^Misurazione riattivata\. .*comunicazioni e promemoria del Banco.*se il Banco ha attivato/,
        'non promette la misurazione: dipende dal Banco e dal tipo di avviso');
});

test('informativa cambiata dopo la lettura: la riattivazione non passa, rilegge e chiede di rileggerla', async t => {
    const server = serverConsensi({ attiva: false, sceltaIl: SCELTA_IL });
    const pagina = paginaProfilo(t, server);
    await pagina.avvia();
    server.stato.misurazione.versioneInVigore = 'prova-2027-01-10';
    server.risposte.scelta = corpo => (corpo.versione === 'prova-2027-01-10' ? null
        : Response.json({ codice: 'TESTI_CAMBIATI', messaggio: 'Testi cambiati', campi: {} }, { status: 409 }));

    await pagina.clic(pagina.leva);

    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]),
        [['GET', CONSENSI], ['PUT', SCELTA], ['GET', CONSENSI]], 'rilegge le scelte');
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.esito.textContent, INFORMATIVA_CAMBIATA, 'l’avviso resta dopo la nuova lettura');

    await pagina.clic(pagina.leva);
    assert.deepEqual(pagina.put().at(-1).corpo, { consenso: true, versione: 'prova-2027-01-10' });
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');
});

test('escludersi chiede conferma: annullando non cambia nulla, confermando esclude', async t => {
    const pagina = paginaProfilo(t, serverConsensi());
    await pagina.avvia();
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'true');

    await pagina.clic(pagina.leva, 'annulla');
    assert.deepEqual(pagina.put(), []);
    const dialogo = pagina.documento._dialog;
    assert.equal(dialogo.querySelector('#' + dialogo.getAttribute('aria-labelledby')).textContent,
        'Escluderti dalla misurazione delle aperture?');
    assert.deepEqual(dialogo.querySelectorAll('button').map(b => [b.textContent, b.className]),
        [['Indietro', 'btn btn-secondary'], ['Escludimi', 'btn btn-danger']]);

    await pagina.clic(pagina.leva, 'conferma');
    assert.deepEqual(pagina.put(), [{ metodo: 'PUT', url: SCELTA, corpo: { consenso: false, versione: IN_VIGORE } }]);
    assert.equal(pagina.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.esito.textContent, ESCLUSIONE_REGISTRATA);
    assert.equal(pagina.stato.textContent, 'Esclusa dal 12 dic 2026, 11:30');
});

test('se la lettura non riesce nasconde l’interruttore e «Riprova» rilegge', async t => {
    const server = serverConsensi();
    server.risposte.lettura = () => Response.json({ codice: 'INTERNAL_SERVER_ERROR', messaggio: 'Non disponibile' },
        { status: 500 });
    const pagina = paginaProfilo(t, server);
    await pagina.avvia();
    assert.equal(pagina.leva.hidden, true);
    assert.equal(pagina.riprova.hidden, false);
    assert.notEqual(pagina.esito.textContent, '');

    server.risposte.lettura = null;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.leva.hidden, false);
    assert.equal(pagina.riprova.hidden, true);
});
