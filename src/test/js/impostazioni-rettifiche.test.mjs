/**
 * Scheda «Rettifiche» del Banco: una riga a interruttore per regola (schede delle OPT, schede degli operatori), stato
 * con la scadenza, scelta del giorno di scadenza per le regole aperte, conflitto con un altro account, errori, letture e
 * salvataggi di un'apertura precedente che arrivano tardi.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    descriviRettifiche, descriviScadenza, giornoDiRoma, initImpostazioniMonitoraggioBanco, scadenzaDaInviare
} from '../../main/resources/static/js/impostazioni-monitoraggio.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const OPT = '/api/monitoraggio/configurazione-opt';
const SCHEDE = '/api/monitoraggio/configurazione-schede';
const ADESSO = Date.parse('2026-12-08T10:00:00Z');
// 15 gennaio 2027, fine della giornata a Roma (UTC+1).
const FINE_15_GENNAIO = '2027-01-15T22:59:59Z';

const nodo = (tag, id, campi = {}) => Object.assign(new NodoFinto(tag, { id }), campi);

/** Server delle due regole, con revisione: il test può cambiarle «da un altro account». */
function serverRegole({ opt = {}, schede = {} } = {}) {
    const regole = {
        [OPT]: { correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 1, ...opt },
        [SCHEDE]: { correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 1, ...schede }
    };
    const risposte = { lettura: null, salvataggio: null };
    const rispondi = (metodo, url, corpo) => {
        if (metodo === 'GET') return risposte.lettura?.(url) ?? Response.json({ ...regole[url] });
        const errore = risposte.salvataggio?.(url, corpo);
        if (errore) return errore;
        const regola = regole[url];
        if (corpo.versioneRecord !== regola.versioneRecord) {
            return Response.json({ codice: 'CONFLICT', messaggio: 'Regole cambiate' }, { status: 409 });
        }
        const scadenza = corpo.scadenzaCorrezioni?.endsWith('T23:59:59')
            ? new Date(Date.parse(corpo.scadenzaCorrezioni + '+01:00')).toISOString()
            : corpo.scadenzaCorrezioni;
        Object.assign(regola, { correzioniAbilitate: corpo.correzioniAbilitate, scadenzaCorrezioni: scadenza,
            versioneRecord: regola.versioneRecord + 1 });
        return Response.json({ ...regola });
    };
    return { regole, risposte, rispondi };
}

function riga(suffisso, esito) {
    const leva = nodo('button', `leva-correzioni-${suffisso}`, { disabled: true });
    leva.setAttribute('aria-checked', 'false');
    const campo = nodo('input', `data-correzioni-${suffisso}`, { name: 'scadenza' });
    campo.setAttribute('aria-describedby', `aiuto-correzioni-${suffisso}`);
    const salva = nodo('button', null);
    salva.setAttribute('type', 'submit');
    const modulo = nodo('form', `scadenza-correzioni-${suffisso}`, { hidden: true, elements: { scadenza: campo } });
    modulo.append(campo, salva);
    return {
        leva, campo, salva, modulo,
        stato: nodo('p', `stato-correzioni-${suffisso}`),
        riprova: nodo('button', `riprova-regole-correzioni-${suffisso}`, { hidden: true }),
        esito: nodo('p', esito)
    };
}

function paginaRettifiche(t, server, { visibile = true } = {}) {
    const chiamate = [];
    const iscrizioni = [];
    const ascoltatori = new Map();
    const sezione = nodo('section', 'impostazioni');
    const scheda = nodo('section', 'impostazioni-rettifiche', { hidden: !visibile });
    scheda.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const opt = riga('opt', 'config-correzioni-esito');
    const schede = riga('schede', 'config-correzioni-schede-esito');
    const perId = new Map([scheda, ...Object.values(opt), ...Object.values(schede)].filter(n => n.id).map(n => [n.id, n]));
    const documento = {
        getElementById: id => perId.get(id) ?? null,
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
            return server.rispondi(metodo, url, corpo);
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    t.mock.timers.enable({ apis: ['Date'], now: ADESSO });
    const attendi = async () => {
        for (let i = 0; i < 3; i++) await new Promise(setImmediate);
    };
    const clic = async pulsante => {
        await pulsante.dispatch('click');
        await attendi();
    };
    const salvaGiorno = async (righe, giorno) => {
        righe.campo.value = giorno;
        await righe.modulo.dispatch('submit');
        await attendi();
    };
    const nuovaApertura = async () => {
        pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE, null, documento);
        await attendi();
    };
    const salvataggi = () => chiamate.filter(({ metodo }) => metodo === 'PUT');
    return {
        opt, schede, scheda, chiamate, documento, clic, salvaGiorno, nuovaApertura, salvataggi,
        avvia: () => initImpostazioniMonitoraggioBanco({
            segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
        }),
        iscrizioni,
        /** Un altro account del Banco ha cambiato le regole. */
        segnale: async () => {
            await Promise.all(iscrizioni.map(({ aggiorna }) => aggiorna({ automatica: true, segnale: true })));
            await attendi();
        }
    };
}

test('giornoDiRoma e descriviScadenza: il giorno di Roma, con l’ora solo se la scadenza non chiude a fine giornata', () => {
    assert.equal(giornoDiRoma(FINE_15_GENNAIO), '2027-01-15');
    assert.equal(giornoDiRoma('2026-06-30T22:30:00Z'), '2026-07-01', 'in estate Roma è a UTC+2');
    assert.equal(giornoDiRoma(null), '');
    assert.equal(descriviScadenza(FINE_15_GENNAIO), '15 gen 2027');
    assert.equal(descriviScadenza('2027-01-15T16:30:00Z'), '15 gen 2027, 17:30');
    assert.equal(descriviScadenza(null), '');
});

test('descriviRettifiche: chiuse, aperte senza scadenza, aperte fino al giorno, scadute', () => {
    const adesso = ADESSO;
    assert.deepEqual(descriviRettifiche({ correzioniAbilitate: false, scadenzaCorrezioni: FINE_15_GENNAIO }, adesso),
        { testo: 'Chiuse', tono: '' });
    assert.deepEqual(descriviRettifiche({ correzioniAbilitate: true, scadenzaCorrezioni: null }, adesso),
        { testo: 'Aperte, senza scadenza', tono: 'ok' });
    assert.deepEqual(descriviRettifiche({ correzioniAbilitate: true, scadenzaCorrezioni: FINE_15_GENNAIO }, adesso),
        { testo: 'Aperte fino al 15 gen 2027', tono: 'ok' });
    assert.deepEqual(descriviRettifiche({ correzioniAbilitate: true, scadenzaCorrezioni: '2026-12-01T22:59:59Z' }, adesso),
        { testo: 'Scadute il 1 dic 2026', tono: 'attesa' });
});

test('scadenzaDaInviare: nessuna, quella salvata se il giorno non cambia, fine del giorno scelto, mai nel passato', () => {
    assert.deepEqual(scadenzaDaInviare('', FINE_15_GENNAIO, '2026-12-08'), { scadenza: null });
    assert.deepEqual(scadenzaDaInviare('2027-01-15', '2027-01-15T16:30:00Z', '2026-12-08'), { scadenza: '2027-01-15T16:30:00Z' });
    assert.deepEqual(scadenzaDaInviare('2027-02-01', FINE_15_GENNAIO, '2026-12-08'), { scadenza: '2027-02-01T23:59:59' });
    assert.deepEqual(scadenzaDaInviare('2026-12-08', null, '2026-12-08'), { scadenza: '2026-12-08T23:59:59' }, 'oggi vale');
    assert.deepEqual(scadenzaDaInviare('2026-12-07', null, '2026-12-08'), { errore: 'Scegli oggi o un giorno successivo.' });
    assert.deepEqual(scadenzaDaInviare('2026-12-01', '2026-12-01T22:59:59Z', '2026-12-08'),
        { scadenza: '2026-12-01T22:59:59Z' }, 'una scadenza già passata e lasciata com’è non è un errore nuovo');
});

test('le due regole si leggono quando la scheda si vede: interruttore, stato e scadenza solo per quelle aperte', async t => {
    const server = serverRegole({ opt: { correzioniAbilitate: true, scadenzaCorrezioni: FINE_15_GENNAIO } });
    const pagina = paginaRettifiche(t, server, { visibile: false });
    await pagina.avvia();
    assert.deepEqual(pagina.chiamate, []);

    pagina.scheda.hidden = false;
    pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: pagina.scheda }, pagina.documento);
    await new Promise(setImmediate);
    await new Promise(setImmediate);
    assert.deepEqual(pagina.chiamate.map(({ url }) => url), [OPT, SCHEDE]);

    assert.equal(pagina.opt.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.opt.leva.disabled, false);
    assert.equal(pagina.opt.stato.textContent, 'Aperte fino al 15 gen 2027');
    assert.equal(pagina.opt.stato.dataset.tono, 'ok');
    assert.equal(pagina.opt.modulo.hidden, false);
    assert.equal(pagina.opt.campo.value, '2027-01-15');
    assert.equal(pagina.opt.campo.min, '2026-12-08');

    assert.equal(pagina.schede.leva.getAttribute('aria-checked'), 'false');
    assert.equal(pagina.schede.stato.textContent, 'Chiuse');
    assert.equal(pagina.schede.stato.dataset.tono, undefined);
    assert.equal(pagina.schede.modulo.hidden, true);
});

test('le rettifiche aperte da un altro account del Banco compaiono da sole, senza messaggi', async t => {
    const server = serverRegole();
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();
    assert.deepEqual(pagina.iscrizioni.map(({ argomento }) => argomento), ['impostazioni']);
    const letture = pagina.chiamate.length;

    Object.assign(server.regole[OPT], { correzioniAbilitate: true, scadenzaCorrezioni: FINE_15_GENNAIO, versioneRecord: 2 });
    await pagina.segnale();

    assert.equal(pagina.chiamate.length, letture + 2, 'si rileggono le due regole');
    assert.equal(pagina.opt.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.opt.stato.textContent, 'Aperte fino al 15 gen 2027');
    assert.equal(pagina.opt.campo.value, '2027-01-15');
    assert.equal(pagina.opt.esito.textContent, '');

    // Chiuderla parte dalla revisione riletta.
    await pagina.clic(pagina.opt.leva);
    assert.equal(pagina.salvataggi().at(-1).corpo.versioneRecord, 2);
});

test('aprire una regola la salva senza scadenza e mostra il giorno da scegliere; chiuderla toglie la scadenza', async t => {
    const server = serverRegole({ schede: { versioneRecord: 5 } });
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();

    await pagina.clic(pagina.schede.leva);
    assert.deepEqual(pagina.salvataggi(), [{ metodo: 'PUT', url: SCHEDE,
        corpo: { correzioniAbilitate: true, scadenzaCorrezioni: null, versioneRecord: 5 } }]);
    assert.equal(pagina.schede.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.schede.leva.getAttribute('aria-busy'), null);
    assert.equal(pagina.schede.stato.textContent, 'Aperte, senza scadenza');
    assert.equal(pagina.schede.modulo.hidden, false);

    await pagina.salvaGiorno(pagina.schede, '2027-01-15');
    await pagina.clic(pagina.schede.leva);
    assert.deepEqual(pagina.salvataggi().at(-1).corpo, { correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 7 });
    assert.equal(pagina.schede.stato.textContent, 'Chiuse');
    assert.equal(pagina.schede.modulo.hidden, true);
    assert.equal(pagina.opt.leva.getAttribute('aria-checked'), 'false', 'l’altra regola non cambia');
});

test('il giorno scelto vale fino a fine giornata a Roma; il campo vuoto toglie la scadenza', async t => {
    const server = serverRegole({ opt: { correzioniAbilitate: true } });
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();

    await pagina.salvaGiorno(pagina.opt, '2027-01-15');
    assert.deepEqual(pagina.salvataggi().at(-1).corpo,
        { correzioniAbilitate: true, scadenzaCorrezioni: '2027-01-15T23:59:59', versioneRecord: 1 });
    assert.equal(pagina.opt.stato.textContent, 'Aperte fino al 15 gen 2027');
    assert.equal(pagina.opt.esito.textContent, 'Salvato: aperte fino al 15 gen 2027.');
    assert.equal(pagina.opt.campo.value, '2027-01-15');

    await pagina.salvaGiorno(pagina.opt, '');
    assert.deepEqual(pagina.salvataggi().at(-1).corpo, { correzioniAbilitate: true, scadenzaCorrezioni: null, versioneRecord: 2 });
    assert.equal(pagina.opt.esito.textContent, 'Salvato: aperte, senza scadenza.');
});

test('un giorno già passato resta un errore sul campo e non parte', async t => {
    const server = serverRegole({ opt: { correzioniAbilitate: true } });
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();

    await pagina.salvaGiorno(pagina.opt, '2026-12-01');
    assert.deepEqual(pagina.salvataggi(), []);
    assert.equal(pagina.opt.esito.textContent, 'Scegli oggi o un giorno successivo.');
    assert.equal(pagina.opt.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.opt.campo.getAttribute('aria-describedby'), 'aiuto-correzioni-opt config-correzioni-esito');
    assert.equal(pagina.documento.activeElement, pagina.opt.campo);

    await pagina.opt.campo.dispatch('input');
    assert.equal(pagina.opt.campo.getAttribute('aria-invalid'), null);
    assert.equal(pagina.opt.campo.getAttribute('aria-describedby'), 'aiuto-correzioni-opt');
});

test('salvando lo stesso giorno di una scadenza con un orario si reinvia l’istante salvato', async t => {
    const server = serverRegole({ opt: { correzioniAbilitate: true, scadenzaCorrezioni: '2027-01-15T16:30:00Z' } });
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();
    assert.equal(pagina.opt.stato.textContent, 'Aperte fino al 15 gen 2027, 17:30');

    await pagina.salvaGiorno(pagina.opt, '2027-01-15');
    assert.equal(pagina.salvataggi().at(-1).corpo.scadenzaCorrezioni, '2027-01-15T16:30:00Z');
});

test('se un altro account ha cambiato la regola rilegge quella in vigore e lo dice', async t => {
    const server = serverRegole();
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();
    Object.assign(server.regole[OPT], { correzioniAbilitate: true, versioneRecord: 4 });

    await pagina.clic(pagina.opt.leva);
    assert.deepEqual(pagina.chiamate.filter(({ url }) => url === OPT).map(({ metodo }) => metodo), ['GET', 'PUT', 'GET']);
    assert.equal(pagina.opt.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.opt.stato.textContent, 'Aperte, senza scadenza');
    assert.match(pagina.opt.esito.textContent, /^Un altro account del Banco ha cambiato questa regola nel frattempo/);

    await pagina.clic(pagina.opt.leva);
    assert.deepEqual(pagina.salvataggi().at(-1).corpo, { correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 4 });
});

test('una lettura non riuscita propone di riprovare solo per quella regola', async t => {
    const server = serverRegole();
    server.risposte.lettura = url => (url === SCHEDE ? Response.json({ messaggio: 'Database non raggiungibile' }, { status: 500 }) : null);
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();
    assert.equal(pagina.schede.esito.textContent, 'Database non raggiungibile');
    assert.equal(pagina.schede.leva.hidden, true);
    assert.equal(pagina.schede.riprova.hidden, false);
    assert.equal(pagina.opt.leva.hidden, false);

    server.risposte.lettura = null;
    await pagina.clic(pagina.schede.riprova);
    assert.equal(pagina.schede.leva.hidden, false);
    assert.equal(pagina.schede.leva.disabled, false);
    assert.equal(pagina.schede.riprova.hidden, true);
    assert.equal(pagina.schede.stato.textContent, 'Chiuse');
});

test('a ogni nuova apertura le regole si rileggono e un giorno scritto ma non salvato resta nel campo', async t => {
    const server = serverRegole({ opt: { correzioniAbilitate: true, scadenzaCorrezioni: FINE_15_GENNAIO } });
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();
    pagina.opt.campo.value = '2027-03-31';
    server.regole[SCHEDE].correzioniAbilitate = true;

    await pagina.nuovaApertura();
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length, 4);
    assert.equal(pagina.opt.campo.value, '2027-03-31');
    assert.equal(pagina.schede.leva.getAttribute('aria-checked'), 'true');
});

/** Risposta che il test consegna quando vuole, per una lettura o un salvataggio lenti. */
function rispostaInSospeso() {
    let consegna;
    const risposta = new Promise(risolvi => { consegna = risolvi; });
    return { risposta, consegna };
}

test('una lettura di un’apertura precedente ancora in corso non vale per la nuova, che rilegge e riattiva gli interruttori', async t => {
    const server = serverRegole();
    const lenta = rispostaInSospeso();
    server.risposte.lettura = url => (url === OPT ? lenta.risposta : null);
    const pagina = paginaRettifiche(t, server);
    void pagina.avvia();
    await new Promise(setImmediate);
    await new Promise(setImmediate);
    assert.equal(pagina.opt.leva.disabled, true);

    server.risposte.lettura = null;
    server.regole[OPT].correzioniAbilitate = true;
    await pagina.nuovaApertura();
    assert.equal(pagina.chiamate.filter(({ metodo, url }) => metodo === 'GET' && url === OPT).length, 2);
    assert.equal(pagina.opt.leva.getAttribute('aria-checked'), 'true');
    assert.equal(pagina.opt.leva.disabled, false);
    assert.equal(pagina.opt.salva.disabled, false);
    assert.equal(pagina.opt.stato.textContent, 'Aperte, senza scadenza');

    lenta.consegna(Response.json({ correzioniAbilitate: false, scadenzaCorrezioni: null, versioneRecord: 1 }));
    await new Promise(setImmediate);
    await new Promise(setImmediate);
    assert.equal(pagina.opt.leva.getAttribute('aria-checked'), 'true', 'il risultato superato si scarta');
    assert.equal(pagina.opt.stato.textContent, 'Aperte, senza scadenza');
    assert.equal(pagina.opt.leva.disabled, false);
});

test('un salvataggio di un’apertura precedente non scrive «Salvato» né cambia la regola mostrata', async t => {
    const server = serverRegole({ opt: { correzioniAbilitate: true } });
    const pagina = paginaRettifiche(t, server);
    await pagina.avvia();
    const lento = rispostaInSospeso();
    server.risposte.salvataggio = () => lento.risposta;
    pagina.opt.campo.value = '2027-01-15';
    const salvataggio = pagina.opt.modulo.dispatch('submit');
    await new Promise(setImmediate);
    assert.equal(pagina.opt.leva.disabled, true);

    server.risposte.salvataggio = null;
    await pagina.nuovaApertura();
    assert.equal(pagina.opt.leva.disabled, false);

    lento.consegna(Response.json({ correzioniAbilitate: true, scadenzaCorrezioni: FINE_15_GENNAIO, versioneRecord: 2 }));
    await salvataggio;
    await new Promise(setImmediate);
    assert.equal(pagina.opt.esito.textContent, '');
    assert.equal(pagina.opt.stato.textContent, 'Aperte, senza scadenza');
    assert.equal(pagina.opt.leva.disabled, false);
});
