/*
 * Card «Conferme di lettura» della panoramica del Banco: per ogni comunicazione recente il titolo, la barra e la quota
 * di destinatari che hanno confermato, come percentuale e come «202 su 452». Si verificano l'arrotondamento ai bordi,
 * il testo letto dai lettori di schermo e il template della card. Il DOM è quello minimo condiviso dai test
 * dell'interfaccia; solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';
import {
    cellaAperture, nomeMese, percentualeConferme, riepilogoAperture, rigaConferme, seguiPanoramica
} from '../../main/resources/static/js/area-banco.js';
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

test('la riga mostra titolo, percentuale e «202 su 452»; la barra è larga quanto la percentuale e resta muta', t => {
    installaDocumento(t);
    const riga = rigaConferme({ titolo: 'Orari degli sportelli', destinatari: 452, confermate: 202 });

    assert.equal(riga.tagName, 'LI');
    assert.equal(riga.querySelector('.pan-nome').textContent, 'Orari degli sportelli');
    const quota = riga.querySelector('.pan-quota');
    assert.equal(quota.querySelector('strong').textContent, '45%');
    assert.equal(quota.querySelector('span').textContent, '202 su 452');
    const traccia = riga.querySelector('.pan-traccia');
    assert.equal(traccia.getAttribute('aria-hidden'), 'true', 'i numeri accanto dicono già la stessa cosa');
    assert.equal(traccia.querySelector('.pan-piena').style.width, '45%');
    assert.equal(riga.title, 'Orari degli sportelli: 202 su 452 hanno confermato la lettura');
    assert.deepEqual(riga.children.map(figlio => figlio.className), ['pan-nome', 'pan-traccia', 'pan-quota'],
        'titolo a sinistra, barra al centro, numeri a destra');
});

test('i numeri grandi hanno il separatore delle migliaia e un titolo vuoto diventa «Senza oggetto»', t => {
    installaDocumento(t);
    const riga = rigaConferme({ titolo: '', destinatari: 20000, confermate: 12040 });

    assert.equal(riga.querySelector('.pan-nome').textContent, 'Senza oggetto');
    assert.equal(riga.querySelector('.pan-quota span').textContent, '12.040 su 20.000');
    assert.equal(riga.querySelector('.pan-quota strong').textContent, '60%');

    const nessuna = rigaConferme({ titolo: 'Incontro di coordinamento', destinatari: 20, confermate: 0 });
    assert.equal(nessuna.querySelector('.pan-quota strong').textContent, '0%');
    assert.equal(nessuna.querySelector('.pan-piena').style.width, '0%');
});

test('il template chiama la card «Conferme di lettura» e spiega in una riga cosa conta', () => {
    const html = readFileSync(DASHBOARD, 'utf8');
    const card = html.match(/<section[^>]*aria-labelledby="pan-ricezioni"[^>]*>([\s\S]*?)<\/section>/)?.[1] ?? '';

    assert.match(card, /<h2 id="pan-ricezioni">Conferme di lettura<\/h2>/);
    assert.match(card, /Quanti destinatari hanno confermato di aver letto le ultime comunicazioni\./);
    assert.match(card, /<div id="pan-comunicazioni"><\/div>/);
    assert.doesNotMatch(html, /Comunicazioni confermate/);
});

test('«Aperture email»: un mese per riga dal server, una colonna per tipologia, senza totali', t => {
    installaDocumento(t);
    const [tabella, ...altro] = riepilogoAperture({
        misurazioneAttiva: true,
        gruppi: [
            { mese: '2026-12', genere: 'COMUNICAZIONE', stato: 'IN_CORSO', definitivoDal: '2027-01-07T23:00:00Z' },
            { mese: '2026-11', genere: 'COMUNICAZIONE', stato: 'DEFINITIVO', definitivoDal: '2026-12-07T23:00:00Z',
                invii: 1240, aperture: 1 },
            { mese: '2026-11', genere: 'PROMEMORIA', stato: 'DATI_INSUFFICIENTI', definitivoDal: '2026-12-07T23:00:00Z' }
        ]
    });

    assert.deepEqual(altro, [], 'con la misurazione accesa nessuna nota');
    assert.equal(tabella.className, 'pan-tabella');
    assert.equal(tabella.querySelector('caption').className, 'sr-only');
    assert.deepEqual(tabella.querySelectorAll('thead th').map(th => [th.textContent, th.scope]),
        [['Mese', 'col'], ['Comunicazioni', 'col'], ['Promemoria', 'col']]);
    const righe = tabella.querySelectorAll('tbody tr');
    assert.deepEqual(righe.map(riga => riga.dataset.mese), ['2026-12', '2026-11'], 'l’ordine è quello del server');
    assert.deepEqual(righe.map(riga => [riga.querySelector('th').textContent, riga.querySelector('th').scope]),
        [['Dicembre 2026', 'row'], ['Novembre 2026', 'row']]);
    const celle = righe.map(riga => riga.querySelectorAll('.pan-cella').map(c => [c.dataset.stato, c.textContent]));
    assert.deepEqual(celle, [
        [['IN_CORSO', 'In corsoDefinitivo dall’8 gen'], ['NESSUNA', 'Nessuna email misurata']],
        [['DEFINITIVO', '1%1 aperta su 1240'], ['DATI_INSUFFICIENTI', 'Dati insufficientiMeno di 10 destinatari']]
    ]);
    assert.doesNotMatch(tabella.textContent, /Totale/);
});

test('«Aperture email» spenta o vuota lo dice invece di mostrare una tabella vuota', t => {
    installaDocumento(t);
    assert.deepEqual(riepilogoAperture({ misurazioneAttiva: true, gruppi: [] }).map(p => p.textContent),
        ['Nessuna email misurata finora.']);
    const spenta = riepilogoAperture({ misurazioneAttiva: false, gruppi: [] });
    assert.deepEqual(spenta.map(p => p.textContent),
        ['La misurazione è spenta: si accende dalle Impostazioni, nella scheda Privacy dei dati.']);
    const conStorico = riepilogoAperture({ misurazioneAttiva: false, gruppi: [
        { mese: '2026-10', genere: 'PROMEMORIA', stato: 'DEFINITIVO', definitivoDal: '2026-11-07T23:00:00Z',
            invii: 12, aperture: 12 }
    ] });
    assert.deepEqual(conStorico.map(nodo => nodo.tagName), ['P', 'TABLE'], 'i mesi già misurati restano visibili');
    assert.equal(conStorico[1].querySelector('.pan-cella strong').textContent, '100%');
    assert.equal(cellaAperture(undefined).querySelector('.pan-cella').dataset.stato, 'NESSUNA');
    assert.equal(nomeMese('2027-01'), 'Gennaio 2027');
});

test('il riquadro «Aperture email» non è più un’anteprima e spiega la stima', () => {
    const html = readFileSync(DASHBOARD, 'utf8');
    const card = html.match(/<section[^>]*aria-labelledby="pan-aperture-titolo"[^>]*>([\s\S]*?)<\/section>/)?.[0] ?? '';

    assert.match(card, /<h2 id="pan-aperture-titolo">Aperture email<\/h2><span class="badge-stima">Stima<\/span>/);
    assert.match(card, /<div id="pan-aperture"><\/div>/);
    assert.match(card, /<summary>Come leggere la stima<\/summary>/);
    assert.doesNotMatch(card, /data-funzione-inattiva|anteprima|type="date"/);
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
    gestori.get('impostazioni')();
    assert.deepEqual(riletture, [['pan-stati', 'pan-lista'], ['pan-comunicazioni'], ['pan-utenze'], ['pan-aperture']],
        'l’interruttore della misurazione è un’impostazione');

    panoramica.hidden = true;
    gestori.get('richieste')();
    gestori.get('utenze')();
    assert.equal(riletture.length, 4, 'nascosta non legge');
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
    const parti = Object.fromEntries(['panoramica', 'pan-stati', 'pan-lista', 'pan-comunicazioni']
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
