/*
 * Panoramica del Banco. Il riquadro «Lettura delle comunicazioni» mostra per ogni comunicazione le conferme di lettura
 * e le aperture dal pulsante dell'email, come percentuale e come «202 su 452». Si verificano l'arrotondamento ai bordi,
 * il testo letto dai lettori di schermo, il template e le riletture automatiche. Il DOM è quello minimo condiviso dai
 * test dell'interfaccia; solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';
import {
    elencoLettura, nomeMese, percentualeConferme, rigaLettura, seguiPanoramica
} from '../../main/resources/static/js/area-banco.js';
import { ACCORPAMENTO, creaAggiornamenti } from '../../main/resources/static/js/aggiornamenti.js';
import { FlussoFinto } from './supporto/flusso-finto.mjs';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const DASHBOARD = new URL('../../main/resources/templates/banco/dashboard.html', import.meta.url);

/** Elemento finto con lo stile in linea, che la barra delle conferme imposta. */
const creaElemento = tag => Object.assign(new NodoFinto(tag), { style: {} });

function installaDocumento(t) {
    sostituisciGlobale(t, 'document', { createElement: creaElemento });
}

test('la percentuale si arrotonda ma dice 100 solo con tutti e 0 solo con nessuno', () => {
    assert.equal(percentualeConferme(202, 452), 45);
    assert.equal(percentualeConferme(351, 452), 78);
    assert.equal(percentualeConferme(13, 20), 65);
    assert.equal(percentualeConferme(452, 452), 100);
    assert.equal(percentualeConferme(451, 452), 99, 'manca ancora una conferma');
    assert.equal(percentualeConferme(1, 452), 1, 'una conferma c’è già');
    assert.equal(percentualeConferme(0, 452), 0);
});

test('una comunicazione senza destinatari o con dati mancanti vale 0 invece di un numero non valido', () => {
    assert.equal(percentualeConferme(0, 0), 0);
    assert.equal(percentualeConferme(3, 0), 0);
    assert.equal(percentualeConferme(undefined, 10), 0);
    assert.equal(percentualeConferme(4, undefined), 0);
    assert.equal(percentualeConferme(null, null), 0);
});

const RIGA = Object.freeze({
    id: 'c0ffee00-0000-4000-8000-000000000001', titolo: 'Orari degli sportelli', genere: 'COMUNICAZIONE',
    inviataIl: '2026-12-10T09:00:00Z', destinatariTipo: 'TUTTE_LE_OPT', destinatari: 452, confermate: 202,
    emailConsegnate: 440, emailAperte: 110
});

test('la riga apre la comunicazione e mostra conferme e aperture dall’email, con barre mute', t => {
    installaDocumento(t);
    const riga = rigaLettura(RIGA);

    assert.deepEqual(riga.children.map(figlio => figlio.className), ['pan-voce', 'pan-misura', 'pan-misura'],
        'oggetto a sinistra, poi conferme e aperture dall’email');
    const link = riga.querySelector('.pan-voce a');
    assert.equal(link.textContent, 'Orari degli sportelli');
    assert.equal(link.href, '/comunicazioni/' + RIGA.id);
    assert.equal(riga.querySelector('.pan-voce span').textContent, '10 dic 2026 · Tutte le OPT · 452 destinatari');
    const [lette, email] = riga.querySelectorAll('.pan-misura');
    assert.deepEqual([lette.dataset.tipo, email.dataset.tipo], ['lettura', 'email']);
    assert.deepEqual([lette, email].map(m => [m.getAttribute('role'), m.getAttribute('aria-label')]),
        [['group', 'Lettura confermata'], ['group', 'Aperta dall’email']]);
    assert.equal(lette.querySelector('strong').textContent, 'Lette 45%');
    assert.equal(lette.querySelector('p').children[1].textContent, '202 su 452');
    assert.equal(email.querySelector('strong').textContent, 'Email 25%');
    assert.equal(email.querySelector('p').children[1].textContent, '110 su 440 email');
    for (const misura of [lette, email]) {
        const traccia = misura.querySelector('.pan-traccia');
        assert.equal(traccia.getAttribute('aria-hidden'), 'true', 'i numeri accanto dicono già la stessa cosa');
    }
    assert.equal(lette.querySelector('.pan-piena').style.width, '45%');
    assert.equal(email.querySelector('.pan-piena').style.width, '25%');
});

test('promemoria e titolo vuoto si riconoscono; senza email misurabili la misura lo dice invece di 0%', t => {
    installaDocumento(t);
    const riga = rigaLettura({ ...RIGA, titolo: '', genere: 'PROMEMORIA', destinatariTipo: 'GRUPPO_OPERATORI',
        destinatari: 1, confermate: 0, emailConsegnate: 0, emailAperte: 0 });

    assert.equal(riga.querySelector('.pan-voce a').textContent, 'Senza oggetto');
    assert.equal(riga.querySelector('.pan-voce span').textContent,
        'Promemoria · 10 dic 2026 · Gruppo di operatori · 1 destinatario');
    const email = riga.querySelectorAll('.pan-misura')[1];
    assert.equal(email.textContent, 'Email Non misurabile');
    assert.equal(email.querySelector('.pan-traccia'), null);
    assert.equal(nomeMese('2027-01'), 'Gennaio 2027');
});

test('#324 · con una consegna e nessun clic la riga distingue lo zero misurabile dalla lettura confermata', t => {
    installaDocumento(t);
    const riga = rigaLettura({ ...RIGA, destinatari: 1, confermate: 1, emailConsegnate: 1, emailAperte: 0 });

    const lettura = riga.querySelector('[data-tipo="lettura"]');
    const email = riga.querySelector('[data-tipo="email"]');
    assert.equal(lettura.querySelector('strong').textContent, 'Lette 100%', 'conferma in PICUS');
    assert.equal(email.querySelector('strong').textContent, 'Email 0%', 'zero misurabile');
    assert.match(email.textContent, /0 su 1 email/, 'il denominatore è leggibile senza il grafico');
    assert.equal(email.querySelector('.pan-traccia').getAttribute('aria-hidden'), 'true', 'barra solo decorativa');
});

test('il riquadro legge 50 righe per pagina con filtri e ordine, poi mostra mesi, numeri dei tipi e conteggio', async t => {
    const body = new NodoFinto('body');
    sostituisciGlobale(t, 'document', {
        activeElement: body, body, createElement: creaElemento, getElementById: () => null, querySelector: () => null
    });
    sostituisciGlobale(t, 'Option', OpzioneFinta);
    const indirizzi = [];
    const conteggio = new NodoFinto('p');
    const elenco = elencoLettura(new NodoFinto('div', { id: 'pan-lettura' }), {
        conteggio,
        leggi: async indirizzo => {
            indirizzi.push(indirizzo);
            return { elementi: [RIGA], pagina: 0, dimensione: 50, totale: 1, mesi: ['2026-12', '2026-11'],
                perGenere: { comunicazioni: 1, promemoria: 3 } };
        }
    });
    elenco.filtri.get('destinatari').value = 'TUTTE_LE_OPT';
    elenco.ordine.value = 'meno-aperte-email';

    await elenco.carica();

    const indirizzo = new URL(indirizzi.at(-1), 'http://picus.test');
    assert.equal(indirizzo.pathname, '/api/comunicazioni/riepilogo-lettura');
    assert.equal(indirizzo.searchParams.get('dimensione'), '50');
    assert.equal(indirizzo.searchParams.get('destinatari'), 'TUTTE_LE_OPT');
    assert.equal(indirizzo.searchParams.get('ordine'), 'meno-aperte-email');
    assert.deepEqual([...elenco.filtri.keys()], ['mese', 'destinatari', 'genere']);
    assert.deepEqual(elenco.filtri.get('mese').children.map(opzione => [opzione.value, opzione.textContent]),
        [['', 'Tutti i mesi'], ['2026-12', 'Dicembre 2026'], ['2026-11', 'Novembre 2026']]);
    const pillole = elenco.filtri.get('genere').gruppo.children;
    assert.deepEqual(pillole.map(pillola => pillola.textContent), ['Tutte4', 'Comunicazioni1', 'Promemoria3']);
    assert.equal(conteggio.textContent, '1 comunicazione');
    assert.equal(elenco.voci.id, 'pan-lettura-righe');
    assert.equal(elenco.voci.tabIndex, 0, 'l’elenco che scorre si raggiunge con la tastiera');
    assert.equal(elenco.voci.children[0].className, 'pan-riga-lettura');
});

test('il template ha un solo riquadro «Lettura delle comunicazioni» al posto di conferme e aperture email', () => {
    const html = readFileSync(DASHBOARD, 'utf8');
    const card = html.match(/<section[^>]*aria-labelledby="pan-lettura-titolo"[^>]*>([\s\S]*?)<\/section>/)?.[0] ?? '';

    assert.match(card, /<h2 id="pan-lettura-titolo">Lettura delle comunicazioni<\/h2>/);
    assert.match(card, /<div id="pan-lettura"><\/div>/);
    assert.match(card, /id="pan-lettura-conteggio"/);
    assert.doesNotMatch(html, /pan-aperture|pan-ricezioni|Aperture email|badge-stima|immagine invisibile/);
});

test('la panoramica rilegge i segnali solo sullo schermo; nascosta si rilegge tutta quando torna in vista', () => {
    const documento = new EventTarget();
    const panoramica = { hidden: false };
    const altra = { hidden: false };
    const gestori = new Map();
    const riletture = [];
    let complete = 0;
    seguiPanoramica(panoramica, {
        documento,
        segui: (argomento, aggiorna) => gestori.set(argomento, aggiorna),
        rileggi: contenitori => riletture.push(contenitori),
        aggiornaTutta: async () => { complete += 1; }
    });

    gestori.get('richieste')();
    gestori.get('comunicazioni')();
    gestori.get('utenze')();
    assert.deepEqual(riletture, [['pan-stati', 'pan-lista'], ['pan-lettura-righe'], ['pan-utenze']]);
    assert.equal(gestori.has('impostazioni'), false, 'nessuna impostazione cambia più il riquadro');

    panoramica.hidden = true;
    gestori.get('richieste')();
    gestori.get('utenze')();
    assert.equal(riletture.length, 3, 'nascosta non legge');
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: altra }, documento);
    assert.equal(complete, 0);

    panoramica.hidden = false;
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: panoramica }, documento);
    assert.equal(complete, 1, 'tornata in vista si rilegge una volta');
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: panoramica }, documento);
    assert.equal(complete, 1, 'senza segnali persi non rilegge di nuovo');
});

test('chi passa a un altro riquadro durante la rilettura automatica resta su quello ridisegnato', async t => {
    const body = new NodoFinto('body');
    const parti = Object.fromEntries(['panoramica', 'pan-stati', 'pan-lista']
        .map(id => [id, new NodoFinto('div', { id })]));
    sostituisciGlobale(t, 'document', {
        activeElement: body, body, createElement: creaElemento, getElementById: id => parti[id] ?? null
    });
    let trattieni = null;
    t.mock.method(globalThis, 'fetch', async () => {
        await trattieni;
        return Response.json({ elementi: [], perStato: { CREATA: 2, PRESA_IN_CARICO: 1, IN_PROGRAMMAZIONE: 1 } });
    });
    const gestori = new Map();
    seguiPanoramica(parti.panoramica, {
        documento: new EventTarget(),
        segui: (argomento, aggiorna) => gestori.set(argomento, aggiorna)
    });
    await gestori.get('richieste')({ automatica: true });
    // Come nel browser: togliere i riquadri con il fuoco lo riporta al body.
    const stati = parti['pan-stati'];
    const sostituisci = stati.replaceChildren.bind(stati);
    stati.replaceChildren = (...nodi) => {
        const perso = stati.contains(document.activeElement);
        sostituisci(...nodi);
        if (perso) document.activeElement = body;
    };
    const riquadro = indice => stati.children[indice];

    riquadro(0).focus();
    const { risposta, consegna } = rispostaInSospeso();
    trattieni = risposta;
    const lettura = gestori.get('richieste')({ automatica: true });
    riquadro(1).focus();
    consegna();
    await lettura;
    assert.equal(document.activeElement, riquadro(1), 'il fuoco resta su «Presa in carico», scelto durante l’attesa');
});

test('la card «Account» legge i conteggi di tutti gli account senza aspettare la scheda Utenze', async t => {
    const parti = Object.fromEntries(['panoramica', 'pan-utenze'].map(id => [id, new NodoFinto('div', { id })]));
    const body = new NodoFinto('body');
    sostituisciGlobale(t, 'document', {
        activeElement: body, body, createElement: creaElemento, getElementById: id => parti[id] ?? null
    });
    const lette = [];
    t.mock.method(globalThis, 'fetch', async indirizzo => {
        lette.push(String(indirizzo));
        return Response.json({
            elementi: [{ id: 'a1' }], pagina: 0, dimensione: 1, totale: 516,
            perStato: { ATTIVO: 513, IN_ATTESA_DI_ATTIVAZIONE: 2, REVOCATO: 1 }
        });
    });
    const gestori = new Map();
    seguiPanoramica(parti.panoramica, {
        documento: new EventTarget(),
        segui: (argomento, aggiorna) => gestori.set(argomento, aggiorna)
    });

    await gestori.get('utenze')({ automatica: true });

    assert.deepEqual(lette, ['/api/utenze/account?pagina=0&dimensione=1'], 'una pagina di una voce basta per i conteggi');
    const voci = parti['pan-utenze'].children;
    assert.deepEqual(voci.map(voce => voce.dataset.stato), ['ATTIVO', 'IN_ATTESA_DI_ATTIVAZIONE', 'REVOCATO']);
    assert.deepEqual(voci.map(voce => voce.querySelector('dt').textContent),
        ['Attivi', 'In attesa di attivazione', 'Revocati']);
    assert.deepEqual(voci.map(voce => voce.querySelector('dd').textContent), ['513', '2', '1']);
});

test('uno stato senza account vale 0', async t => {
    const parti = Object.fromEntries(['panoramica', 'pan-utenze'].map(id => [id, new NodoFinto('div', { id })]));
    const body = new NodoFinto('body');
    sostituisciGlobale(t, 'document', {
        activeElement: body, body, createElement: creaElemento, getElementById: id => parti[id] ?? null
    });
    t.mock.method(globalThis, 'fetch', async () => Response.json({ elementi: [], perStato: { ATTIVO: 4 } }));
    const gestori = new Map();
    seguiPanoramica(parti.panoramica, {
        documento: new EventTarget(),
        segui: (argomento, aggiorna) => gestori.set(argomento, aggiorna)
    });

    await gestori.get('utenze')({ automatica: true });

    assert.deepEqual(parti['pan-utenze'].children.map(voce => voce.querySelector('dd').textContent), ['4', '0', '0']);
});

/** Panoramica con aggiornamenti veri e un server finto che conta le letture. */
function panoramicaSeguita(t, rispondi) {
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const parti = Object.fromEntries(['panoramica', 'pan-stati', 'pan-lista', 'pan-utenze']
        .map(id => [id, new NodoFinto('div', { id })]));
    const body = new NodoFinto('body');
    sostituisciGlobale(t, 'document', {
        activeElement: body, body, createElement: creaElemento, getElementById: id => parti[id] ?? null
    });
    const lette = [];
    t.mock.method(globalThis, 'fetch', async indirizzo => {
        lette.push(String(indirizzo).split('?')[0]);
        return rispondi();
    });
    const documento = Object.assign(new EventTarget(), { visibilityState: 'visible' });
    const flusso = new FlussoFinto();
    const aggiornamenti = creaAggiornamenti({ documento, apri: () => flusso, verifica: async () => ({}), casuale: () => 0 });
    return {
        parti, lette, documento,
        apri: async () => {
            seguiPanoramica(parti.panoramica, { documento, segui: aggiornamenti.iscrivi });
            aggiornamenti.avvia();
            await attendiGiri();
            assert.deepEqual(lette, [], 'la prima lettura aspetta il flusso');
            flusso.invia('pronto');
            await attendiGiri();
            t.mock.timers.tick(ACCORPAMENTO);
            await attendiGiri();
        }
    };
}

test('all’apertura ogni parte della panoramica si legge una volta sola', async t => {
    const p = panoramicaSeguita(t, () => Response.json({ elementi: [], perStato: {} }));
    await p.apri();
    assert.ok(p.lette.length >= 2);
    assert.equal(new Set(p.lette).size, p.lette.length, 'nessuna lettura ripetuta: ' + p.lette);
});

test('se la prima lettura non riesce la panoramica lo dice nella parte che manca', async t => {
    t.mock.method(console, 'warn', () => {});
    const p = panoramicaSeguita(t, () => Response.json({}, { status: 500 }));
    await p.apri();
    for (const id of ['pan-stati', 'pan-utenze']) {
        assert.match(p.parti[id].children[0].textContent, /^Dati non disponibili/, id);
    }
});

test('aperta su un’altra sezione la panoramica non legge finché non la si mostra', async t => {
    const p = panoramicaSeguita(t, () => Response.json({ elementi: [], perStato: {} }));
    p.parti.panoramica.hidden = true;
    await p.apri();
    assert.deepEqual(p.lette, []);

    p.parti.panoramica.hidden = false;
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: p.parti.panoramica }, p.documento);
    await attendiGiri();
    assert.ok(p.lette.length >= 2, 'mostrandola si legge tutta');
});
