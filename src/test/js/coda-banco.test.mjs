/*
 * Contatore «Richieste» del Banco e apertura della Coda: la voce mostra gli arrivi dall'ultima apertura, la Coda
 * sullo schermo la azzera, una Coda nascosta no, e tornare sulla Coda la rilegge. Server e DOM sono simulati.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { seguiCodaBanco } from '../../main/resources/static/js/coda-banco.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import {
    API_APERTURA_CODA, API_RICHIESTE_NUOVE, CODA_APERTA, avviaRichiesteNuove, segnaCodaAperta
} from '../../main/resources/static/js/richieste-nuove.js';

function documentoFinto() {
    const body = new NodoFinto('body');
    const ascoltatori = new Map();
    return {
        body,
        visibilityState: 'visible',
        createElement: tag => new NodoFinto(tag),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        getElementById: id => body.querySelector('#' + id),
        addEventListener: (nome, fn) => (ascoltatori.get(nome) ?? ascoltatori.set(nome, []).get(nome)).push(fn),
        dispatchEvent: evento => { for (const fn of ascoltatori.get(evento.type) ?? []) fn(evento); return true; }
    };
}

const attendi = async (giri = 5) => {
    for (let i = 0; i < giri; i++) await new Promise(resolve => setImmediate(resolve));
};

test('la voce «Richieste» mostra gli arrivi letti dal server e il numero che porta l’apertura della Coda', async () => {
    const doc = documentoFinto();
    const voce = Object.assign(new NodoFinto('a', { href: '/banco/dashboard#richieste' }), { ownerDocument: doc });
    doc.querySelectorAll = selettore => (selettore.includes('a[href$="#richieste"]') ? [voce] : []);
    const chiamate = [];
    const leggi = async (url, opzioni = {}) => {
        chiamate.push((opzioni.method ?? 'GET') + ' ' + url);
        return url === API_APERTURA_CODA ? { nuove: 0 } : { nuove: 3 };
    };

    avviaRichiesteNuove(doc, { leggi });
    await attendi();
    assert.deepEqual(chiamate, ['GET ' + API_RICHIESTE_NUOVE]);
    assert.match(voce.querySelector('.contatore-notifiche').textContent, /^33 richieste nuove$/);

    const eventi = [];
    doc.addEventListener(CODA_APERTA, evento => eventi.push(evento.detail));
    await segnaCodaAperta(doc, { leggi });
    assert.deepEqual(chiamate.at(-1), 'POST ' + API_APERTURA_CODA);
    assert.deepEqual(eventi, [{ nuove: 0 }]);
    assert.equal(voce.querySelector('.contatore-notifiche'), null, 'la Coda aperta toglie il numero');
});

test('una lettura partita prima dell’apertura della Coda non rimette il numero; quelle partite dopo sì', async () => {
    const doc = documentoFinto();
    const voce = Object.assign(new NodoFinto('a', { href: '/banco/dashboard#richieste' }), { ownerDocument: doc });
    doc.querySelectorAll = selettore => (selettore.includes('a[href$="#richieste"]') ? [voce] : []);
    const letture = [];
    const leggi = url => (url === API_APERTURA_CODA
        ? Promise.resolve({ nuove: 0 })
        : new Promise(rispondi => letture.push(rispondi)));
    const contatore = () => voce.querySelector('.contatore-notifiche');

    const aggiorna = avviaRichiesteNuove(doc, { leggi });
    await attendi();
    assert.equal(letture.length, 1, 'la lettura del contatore è partita');
    await segnaCodaAperta(doc, { leggi });
    assert.equal(contatore(), null, 'l’apertura confermata azzera il numero');

    letture.shift()({ nuove: 3 });
    await attendi();
    assert.equal(contatore(), null, 'la lettura partita prima dell’apertura non rimette «3 richieste nuove»');

    void aggiorna();
    await attendi();
    letture.shift()({ nuove: 1 });
    await attendi();
    assert.match(contatore().textContent, /^11 richiesta nuova$/, 'gli arrivi letti dopo l’apertura restano');
});

/** Dashboard con la sezione Richieste e la scheda Coda, visibili o no. */
function dashboard({ sezioneVisibile = true, codaVisibile = true } = {}) {
    const doc = documentoFinto();
    const sezione = Object.assign(new NodoFinto('section', { id: 'richieste' }), { hidden: !sezioneVisibile });
    const coda = Object.assign(new NodoFinto('div', { id: 'richieste-view-coda' }), { hidden: !codaVisibile });
    sezione.append(coda);
    doc.body.append(sezione);
    const letture = [];
    const aperture = [];
    let mostra = null;
    const carica = async (area, { primaDiMostrare }) => {
        letture.push(area);
        mostra = primaDiMostrare;
        primaDiMostrare({});
    };
    const segna = async documento => { aperture.push(documento); };
    return { doc, sezione, coda, letture, aperture, carica, segna, mostraPagina: () => mostra({}) };
}

test('la Coda sullo schermo azzera il contatore a ogni pagina mostrata; nascosta no', async () => {
    const visibile = dashboard();
    await seguiCodaBanco(visibile.doc, visibile);
    assert.deepEqual(visibile.letture, ['banco']);
    assert.equal(visibile.aperture.length, 1);
    visibile.mostraPagina();
    assert.equal(visibile.aperture.length, 2, 'anche gli aggiornamenti automatici e la presa in carico rileggono e azzerano');

    const altrove = dashboard({ sezioneVisibile: false });
    await seguiCodaBanco(altrove.doc, altrove);
    assert.deepEqual(altrove.letture, ['banco'], 'la Coda si legge comunque all’avvio');
    assert.equal(altrove.aperture.length, 0, 'su un’altra sezione il contatore resta');

    const archivio = dashboard({ codaVisibile: false });
    await seguiCodaBanco(archivio.doc, archivio);
    assert.equal(archivio.aperture.length, 0, 'sull’Archivio il contatore resta');
});

test('tornare sulla Coda la rilegge e azzera; i cambi che la lasciano nascosta o già in vista non la rileggono', async () => {
    const d = dashboard({ sezioneVisibile: false });
    await seguiCodaBanco(d.doc, d);
    assert.equal(d.letture.length, 1);

    pubblica(EVENTI.SCHEDA_MOSTRATA, {}, d.doc);
    await attendi();
    assert.equal(d.letture.length, 1, 'la sezione è ancora nascosta');

    d.sezione.hidden = false;
    pubblica(EVENTI.SEZIONE_MOSTRATA, {}, d.doc);
    await attendi();
    assert.equal(d.letture.length, 2);
    assert.equal(d.aperture.length, 1);

    pubblica(EVENTI.SEZIONE_MOSTRATA, {}, d.doc);
    await attendi();
    assert.equal(d.letture.length, 2, 'già in vista: nessuna nuova lettura');

    d.coda.hidden = true;
    pubblica(EVENTI.SCHEDA_MOSTRATA, {}, d.doc);
    d.coda.hidden = false;
    pubblica(EVENTI.SCHEDA_MOSTRATA, {}, d.doc);
    await attendi();
    assert.equal(d.letture.length, 3, 'di nuovo sulla Coda dopo l’Archivio');
    assert.equal(d.aperture.length, 2);
});

test('un segnale sulle richieste rilegge la Coda solo se è sullo schermo', async () => {
    const d = dashboard();
    const iscrizioni = [];
    const riletture = [];
    await seguiCodaBanco(d.doc, {
        ...d,
        aggiorna: async area => { riletture.push(area); },
        segui: (argomenti, aggiorna) => iscrizioni.push({ argomenti, aggiorna })
    });
    assert.deepEqual(iscrizioni.map(({ argomenti }) => argomenti), ['richieste']);
    const [{ aggiorna }] = iscrizioni;

    await aggiorna();
    assert.deepEqual(riletture, ['banco']);
    d.coda.hidden = true;
    await aggiorna();
    assert.deepEqual(riletture, ['banco'], 'sull’Archivio la Coda si rilegge quando torna in vista');
    d.coda.hidden = false;
    d.doc.visibilityState = 'hidden';
    await aggiorna();
    assert.deepEqual(riletture, ['banco'], 'con la scheda del browser in background si rilegge al ritorno');
});

test('con la scheda del browser in background la Coda non azzera il contatore; al ritorno si rilegge e lo azzera',
    async () => {
        const d = dashboard();
        await seguiCodaBanco(d.doc, d);
        assert.equal(d.aperture.length, 1);

        d.doc.visibilityState = 'hidden';
        d.mostraPagina();
        assert.equal(d.aperture.length, 1, 'una pagina arrivata con la scheda nascosta, anche dopo una lettura partita '
            + 'in primo piano, non azzera');
        d.doc.dispatchEvent({ type: 'visibilitychange' });
        await attendi();
        assert.equal(d.letture.length, 1, 'nascondendo la scheda la Coda non si rilegge');

        d.doc.visibilityState = 'visible';
        d.doc.dispatchEvent({ type: 'visibilitychange' });
        await attendi();
        assert.equal(d.letture.length, 2, 'al ritorno la Coda si rilegge');
        assert.equal(d.aperture.length, 2, 'e azzera il contatore');

        d.sezione.hidden = true;
        d.doc.visibilityState = 'hidden';
        d.doc.dispatchEvent({ type: 'visibilitychange' });
        d.doc.visibilityState = 'visible';
        d.doc.dispatchEvent({ type: 'visibilitychange' });
        await attendi();
        assert.equal(d.letture.length, 2, 'tornando su un’altra sezione la Coda non si rilegge');
        assert.equal(d.aperture.length, 2);
    });

test('un’apertura non registrata resta un errore nel registro, senza fermare la Coda', async t => {
    const d = dashboard();
    const avvisi = t.mock.method(console, 'warn', () => {});
    await seguiCodaBanco(d.doc, { carica: d.carica, segna: async () => { throw new Error('rete'); } });
    await attendi();
    assert.deepEqual(d.letture, ['banco']);
    assert.equal(avvisi.mock.callCount(), 1);
    assert.equal(avvisi.mock.calls[0].arguments[0], 'Apertura della coda non registrata');
});

test('la Coda riletta da un segnale lo dice anche alla registrazione dell’apertura, che non conta come attività', async () => {
    const d = dashboard();
    const iscrizioni = [];
    const riletture = [];
    const segnate = [];
    let primaDiMostrare;
    await seguiCodaBanco(d.doc, {
        ...d,
        carica: async (area, opzioni) => { primaDiMostrare = opzioni.primaDiMostrare; },
        segna: async (documento, opzioni) => { segnate.push(opzioni); },
        aggiorna: async (area, occasione) => { riletture.push(occasione); },
        segui: (argomenti, aggiorna) => iscrizioni.push(aggiorna)
    });
    await iscrizioni[0]({ chiesta: false, automatica: true });
    assert.deepEqual(riletture, [{ chiesta: false, automatica: true }]);
    primaDiMostrare({}, { automatica: true });
    primaDiMostrare({});
    assert.deepEqual(segnate, [{ automatica: true }, { automatica: false }]);

    const chiamate = [];
    const leggi = async (url, opzioni) => {
        chiamate.push(opzioni);
        return { nuove: 0 };
    };
    await segnaCodaAperta(d.doc, { leggi, automatica: true });
    assert.deepEqual(chiamate, [{ method: 'POST', automatica: true }]);
});

test('il contatore riletto da un segnale non conta come attività; una lettura accodata sì, se la chiede chi usa la pagina',
    async () => {
        const doc = documentoFinto();
        const voce = Object.assign(new NodoFinto('a', { href: '/banco/dashboard#richieste' }), { ownerDocument: doc });
        doc.querySelectorAll = selettore => (selettore.includes('a[href$="#richieste"]') ? [voce] : []);
        const letture = [];
        const leggi = (url, opzioni) => new Promise(rispondi => {
            letture.push({ automatica: opzioni.automatica, rispondi: () => rispondi({ nuove: 0 }) });
        });

        const aggiorna = avviaRichiesteNuove(doc, { leggi });
        await attendi();
        void aggiorna({ chiesta: false, automatica: true });
        letture[0].rispondi();
        await attendi();
        void aggiorna({ chiesta: false, automatica: true });
        void aggiorna(new Event('click'));
        letture[1].rispondi();
        await attendi();
        letture[2].rispondi();
        await attendi();
        assert.deepEqual(letture.map(({ automatica }) => automatica), [false, true, false],
            'la prima lettura è dell’avvio, la seconda segue un segnale, la terza anche un clic');
    });
