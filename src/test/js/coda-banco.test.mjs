/*
 * Contatore «Richieste» del Banco e apertura della Coda: la voce mostra gli arrivi dall'ultima apertura, la Coda
 * sullo schermo la azzera, una Coda nascosta no, e tornare sulla Coda la rilegge. Server e DOM sono simulati.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { ACCORPAMENTO, CHIUSURA_NASCOSTA, PRIMA_LETTURA_ENTRO, creaAggiornamenti } from '../../main/resources/static/js/aggiornamenti.js';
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

/** Senza flusso degli aggiornamenti la prima lettura del contatore parte allo scadere della sua attesa massima. */
function primaLettura(t) {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    return () => t.mock.timers.tick(PRIMA_LETTURA_ENTRO);
}

const attendi = async (giri = 5) => {
    for (let i = 0; i < giri; i++) await new Promise(resolve => setImmediate(resolve));
};

test('la voce «Richieste» mostra gli arrivi letti dal server e il numero che porta l’apertura della Coda', async t => {
    const scadenza = primaLettura(t);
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
    assert.deepEqual(chiamate, [], 'la prima lettura aspetta che il server segua la pagina');
    scadenza();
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

test('una lettura partita prima dell’apertura della Coda non rimette il numero; quelle partite dopo sì', async t => {
    const scadenza = primaLettura(t);
    const doc = documentoFinto();
    const voce = Object.assign(new NodoFinto('a', { href: '/banco/dashboard#richieste' }), { ownerDocument: doc });
    doc.querySelectorAll = selettore => (selettore.includes('a[href$="#richieste"]') ? [voce] : []);
    const letture = [];
    const leggi = url => (url === API_APERTURA_CODA
        ? Promise.resolve({ nuove: 0 })
        : new Promise(rispondi => letture.push(rispondi)));
    const contatore = () => voce.querySelector('.contatore-notifiche');

    const aggiorna = avviaRichiesteNuove(doc, { leggi });
    scadenza();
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

test('con la scheda del browser in background la Coda non azzera il contatore e non si rilegge da sola', async () => {
    const d = dashboard();
    await seguiCodaBanco(d.doc, d);
    assert.equal(d.aperture.length, 1);

    d.doc.visibilityState = 'hidden';
    d.mostraPagina();
    assert.equal(d.aperture.length, 1, 'una pagina arrivata con la scheda nascosta, anche dopo una lettura partita '
        + 'in primo piano, non azzera');
    d.doc.dispatchEvent({ type: 'visibilitychange' });
    d.doc.visibilityState = 'visible';
    d.doc.dispatchEvent({ type: 'visibilitychange' });
    await attendi();
    assert.equal(d.letture.length, 1, 'il ritorno sulla scheda lo rilegge il riallineamento degli aggiornamenti');
});

test('una pagina caricata in background con la Coda scelta non la rilegge quando si sceglie di nuovo la Coda', async () => {
    const d = dashboard();
    d.doc.visibilityState = 'hidden';
    await seguiCodaBanco(d.doc, d);
    assert.equal(d.aperture.length, 0, 'in background il contatore resta');

    d.doc.visibilityState = 'visible';
    pubblica(EVENTI.SCHEDA_MOSTRATA, {}, d.doc);
    await attendi();
    assert.equal(d.letture.length, 1, 'la Coda era già la vista scelta');
});

/** Flusso degli aggiornamenti finto: il test sceglie quando arrivano «pronto» e «sostituito». */
class FlussoFinto extends EventTarget {
    readyState = 0;

    close() { this.readyState = 2; }

    invia(nome) {
        this.readyState = 1;
        this.dispatchEvent(new Event(nome));
    }
}

/**
 * Coda collegata agli aggiornamenti veri, con flussi, timer e server finti. Le chiamate registrano letture della Coda
 * e aperture come le vedrebbe il server, con «automatica» per quelle che portano X-Lettura-Automatica; la lettura
 * chiama primaDiMostrare come l'elenco della Coda.
 */
async function codaConAggiornamenti(t) {
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const d = dashboard();
    const flussi = [];
    const aggiornamenti = creaAggiornamenti({
        documento: d.doc,
        apri: () => {
            const flusso = new FlussoFinto();
            flussi.push(flusso);
            return flusso;
        },
        verifica: async () => ({ nonLette: 0 }),
        casuale: () => 0
    });
    const chiamate = [];
    const risposte = [];
    let primaDiMostrare;
    const leggi = ({ automatica = false } = {}) => {
        chiamate.push(automatica ? 'GET automatica' : 'GET');
        if (risposte.shift() === 'errore') throw new Error('rete');
        primaDiMostrare({}, { automatica });
    };
    await seguiCodaBanco(d.doc, {
        carica: async (area, opzioni) => {
            primaDiMostrare = opzioni.primaDiMostrare;
            leggi();
        },
        aggiorna: async (area, occasione) => leggi(occasione),
        segna: async (documento, { automatica }) => { chiamate.push(automatica ? 'POST automatica' : 'POST'); },
        segui: aggiornamenti.iscrivi
    });
    aggiornamenti.avvia();
    const avanza = async ms => {
        t.mock.timers.tick(ms);
        await attendi();
    };
    const visibilita = async stato => {
        d.doc.visibilityState = stato;
        d.doc.dispatchEvent({ type: 'visibilitychange' });
        await attendi();
    };
    flussi.at(-1).invia('pronto');
    await avanza(ACCORPAMENTO);
    chiamate.length = 0;
    return { ...d, flussi, chiamate, risposte, avanza, visibilita };
}

test('con il flusso aperto, tornare sulla scheda del browser rilegge la Coda una volta, da sola, e la registra una volta',
    async t => {
        const c = await codaConAggiornamenti(t);

        await c.visibilita('hidden');
        await c.avanza(5_000);
        await c.visibilita('visible');
        await c.avanza(ACCORPAMENTO);
        assert.deepEqual(c.chiamate, ['GET automatica', 'POST automatica'],
            'una lettura della Coda e, dopo che la pagina è mostrata, una registrazione dell’apertura');

        c.chiamate.length = 0;
        c.risposte.push('errore');
        t.mock.method(console, 'warn', () => {});
        await c.visibilita('hidden');
        await c.visibilita('visible');
        await c.avanza(ACCORPAMENTO);
        assert.deepEqual(c.chiamate, ['GET automatica'], 'la lettura non riesce: nessuna apertura');
        await c.visibilita('hidden');
        await c.visibilita('visible');
        await c.avanza(ACCORPAMENTO);
        assert.deepEqual(c.chiamate, ['GET automatica', 'GET automatica', 'POST automatica'],
            'al ritorno successivo si riprova');

        c.chiamate.length = 0;
        c.sezione.hidden = true;
        pubblica(EVENTI.SEZIONE_MOSTRATA, {}, c.doc);
        await c.visibilita('hidden');
        await c.visibilita('visible');
        await c.avanza(ACCORPAMENTO);
        assert.deepEqual(c.chiamate, [], 'tornando su un’altra sezione la Coda non si rilegge');
        c.sezione.hidden = false;
        pubblica(EVENTI.SEZIONE_MOSTRATA, {}, c.doc);
        await attendi();
        assert.deepEqual(c.chiamate, ['GET', 'POST'], 'chi sceglie la Coda dal menu la apre');
    });

test('con il flusso chiuso o sostituito, il ritorno sulla scheda rilegge la Coda una volta, quando il flusso è di nuovo pronto',
    async t => {
        const c = await codaConAggiornamenti(t);

        await c.visibilita('hidden');
        await c.avanza(CHIUSURA_NASCOSTA);
        await c.visibilita('visible');
        assert.deepEqual(c.chiamate, [], 'la lettura aspetta il flusso riaperto');
        c.flussi.at(-1).invia('pronto');
        await c.avanza(ACCORPAMENTO);
        assert.deepEqual(c.chiamate, ['GET automatica', 'POST automatica']);

        c.flussi.at(-1).invia('sostituito');
        await c.avanza(ACCORPAMENTO);
        c.chiamate.length = 0;
        await c.visibilita('hidden');
        await c.visibilita('visible');
        c.flussi.at(-1).invia('pronto');
        await c.avanza(ACCORPAMENTO);
        assert.deepEqual(c.chiamate, ['GET automatica', 'POST automatica']);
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
    async t => {
        const scadenza = primaLettura(t);
        const doc = documentoFinto();
        const voce = Object.assign(new NodoFinto('a', { href: '/banco/dashboard#richieste' }), { ownerDocument: doc });
        doc.querySelectorAll = selettore => (selettore.includes('a[href$="#richieste"]') ? [voce] : []);
        const letture = [];
        const leggi = (url, opzioni) => new Promise(rispondi => {
            letture.push({ automatica: opzioni.automatica, rispondi: () => rispondi({ nuove: 0 }) });
        });

        const aggiorna = avviaRichiesteNuove(doc, { leggi });
        scadenza();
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
