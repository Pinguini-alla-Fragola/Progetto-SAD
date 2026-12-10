/*
 * Avvisi di annullamento con righe compatte e pannello laterale: cosa dice ogni riga, cosa mostra il pannello, la
 * lettura che toglie il pallino e aggiorna i conteggi, «Successivo» anche oltre la pagina. Il server è simulato e il
 * DOM è quello minimo condiviso dai test dell'interfaccia.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    AvvisiAnnullamento, NOTIFICHE_LETTE, corpoAnnullamento, rigaAvviso
} from '../../main/resources/static/js/avvisi-annullamento-area.js';

class DialogFinto extends NodoFinto {
    open = false;
    style = { removeProperty() {}, setProperty() {} };
    show() { this.open = true; }
    showModal() { this.open = true; }
    close() {
        if (!this.open) return;
        this.open = false;
        this.dispatchEvent({ type: 'close' });
    }
}

const ADESSO = new Date('2026-12-08T10:00:00Z');

function installaDocumento(t) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const body = new NodoFinto('body');
    body.dataset = { utente: 'banco-1' };
    const eventi = [];
    const documento = {
        activeElement: body,
        body,
        eventi,
        createElement: tag => tag === 'dialog' ? new DialogFinto(tag) : new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        querySelector: selettore => body.querySelector(selettore),
        getElementById: id => body.querySelector('#' + id),
        dispatchEvent: evento => { eventi.push(evento.type); return true; }
    };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
    return documento;
}

const attendi = async (giri = 10) => {
    for (let i = 0; i < giri; i++) await new Promise(resolve => setImmediate(resolve));
};

const avviso = (n, campi = {}) => ({
    id: 'a' + n, richiestaId: 'r' + n, nomeMisura: 'Misura ' + n, comune: 'Caserta', destinatario: 'NUCLEO',
    inviataIl: '2026-11-22T10:00:00Z', appuntamentoIl: null, registratoIl: '2026-11-22T15:15:00Z', lettaIl: null,
    ...campi
});

const riepilogo = (n, campi = {}) => ({
    richiestaId: 'r' + n, nomeMisura: 'Misura ' + n, comune: 'Magliano Vetere (SA)', tipoDestinatario: 'NUCLEO',
    personeNucleo: 3, inviataIl: '2026-11-20T15:36:00Z', annullataIl: '2026-11-20T23:36:00Z', autore: 'OPT_RICHIEDENTE',
    motivo: 'Il supporto non è più necessario.', statoPrimaAnnullamento: 'IN_PROGRAMMAZIONE', tappa: 2,
    optRichiedente: 'OPT sintetica 371', erogatore: 'Sportello demo',
    appuntamento: { dataOra: '2026-11-28T16:36:00Z', luogo: 'Sportello demo – Magliano Vetere', aDistanza: false },
    ...campi
});

/** Server simulato: pagine da 2 avvisi su un elenco dato, riepiloghi per richiesta, letture registrate. */
function server(avvisi, { conteggi, errori = {} } = {}) {
    const chiamate = [];
    const leggi = async (url, opzioni = {}) => {
        chiamate.push((opzioni.method ?? 'GET') + ' ' + url);
        if (url.startsWith('/api/avvisi/annullamenti?')) {
            const parametri = new URLSearchParams(url.split('?')[1]);
            const pagina = Number(parametri.get('pagina'));
            return {
                elementi: avvisi.slice(pagina * 2, pagina * 2 + 2).map(voce => ({ ...voce })), pagina, dimensione: 2,
                totale: avvisi.length,
                conteggi: conteggi ?? {
                    tutti: avvisi.length, daLeggere: avvisi.filter(voce => !voce.lettaIl).length,
                    appuntamentoPerso: avvisi.filter(voce => voce.appuntamentoIl).length
                }
            };
        }
        const riepilogoChiesto = url.match(/^\/api\/richieste\/r(\d+)\/annullamento$/);
        if (riepilogoChiesto) {
            const errore = errori['r' + riepilogoChiesto[1]];
            if (errore) throw errore();
            return riepilogo(riepilogoChiesto[1]);
        }
        if (/^\/api\/notifiche\/[^/]+\/lettura$/.test(url) && opzioni.method === 'POST') return null;
        throw new Error('Indirizzo inatteso: ' + url);
    };
    return { leggi, chiamate };
}

function costruisci(t, avvisi, { area = 'opt', ...opzioni } = {}) {
    const documento = installaDocumento(t);
    documento.body.dataset.area = area;
    const vista = new NodoFinto('div', { id: 'richieste-view-avvisi' });
    const contenitore = new NodoFinto('div', { id: 'avvisi-annullamento' });
    const scheda = new NodoFinto('button', { id: 'richieste-tab-avvisi' });
    vista.append(contenitore);
    documento.body.append(scheda, vista);
    const finto = server(avvisi, opzioni);
    const finestra = { matchMedia: () => ({ matches: true, addEventListener() {} }) };
    const elenco = new AvvisiAnnullamento(contenitore, { ospite: vista, scheda, leggi: finto.leggi, documento, finestra });
    return { documento, vista, contenitore, scheda, elenco, ...finto };
}

const righe = contenitore => contenitore.querySelectorAll('.riga-compatta-apri');
const pillola = (contenitore, testo) => contenitore.querySelectorAll('.list-pill')
    .find(pulsante => pulsante.textContent.startsWith(testo));
const pannelloDi = vista => vista.querySelector('.pannello-laterale');

test('la riga dice misura, comune, destinatario, invio e ora dell’avviso, con il pallino se è da leggere', () => {
    const documento = { createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag) };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    try {
        const nuova = rigaAvviso(avviso(1), () => {}, ADESSO);
        const pulsante = nuova.querySelector('.riga-compatta-apri');
        assert.equal(nuova.dataset.avviso, 'a1');
        assert.equal(pulsante.querySelector('.riga-punto').dataset.punto, 'nuovo');
        assert.ok(pulsante.classList.contains('riga-evidente'));
        assert.equal(pulsante.querySelector('.sr-only').textContent, 'Da leggere. ');
        assert.equal(pulsante.querySelector('.riga-sotto').textContent, 'Caserta · Nucleo familiare');
        assert.equal(pulsante.querySelector('.riga-fase').textContent, 'Inviata il 22 nov');
        assert.equal(pulsante.querySelector('.riga-quando').textContent, '22 nov, 16:15');

        const letta = rigaAvviso(avviso(2, {
            lettaIl: '2026-11-23T08:00:00Z', destinatario: 'PERSONA', appuntamentoIl: '2026-11-28T16:36:00Z',
            registratoIl: '2025-11-22T15:15:00Z'
        }), () => {}, ADESSO).querySelector('.riga-compatta-apri');
        assert.equal(letta.querySelector('.riga-punto').dataset.punto, undefined);
        assert.equal(letta.querySelector('.sr-only'), null);
        const fase = letta.querySelector('.riga-fase');
        assert.ok(fase.classList.contains('riga-rilievo'), 'l’appuntamento perso resta visibile anche sul telefono');
        assert.equal(fase.textContent, 'Appuntamento del 28 nov perso');
        assert.equal(letta.querySelector('.riga-quando').textContent, '22 nov 2025, 16:15', 'un altro anno si legge');
    } finally {
        delete globalThis.document;
    }
});

test('il pannello mostra fatti, esito con il motivo, tappe raggiunte, appuntamento saltato e dati d’invio', t => {
    installaDocumento(t);
    const blocchi = corpoAnnullamento(riepilogo(1));
    const classi = blocchi.map(blocco => blocco.className);
    assert.deepEqual(classi, ['pannello-fatti', 'pannello-esito', 'pannello-sezione', 'pannello-tappe', 'pannello-sezione',
        'pannello-appuntamento', 'pannello-dati']);
    const [fatti, esito, , tappe, sezione, appuntamento, dati] = blocchi;
    assert.deepEqual(fatti.children.map(voce => voce.textContent),
        ['Magliano Vetere (SA)', 'OPT sintetica 371', 'Nucleo familiare, 3 persone']);
    assert.equal(esito.querySelector('.pannello-esito-titolo').textContent, 'Annullata dall’OPT il 21 nov alle 00:36');
    assert.equal(esito.querySelector('.pannello-esito-testo').textContent, '«Il supporto non è più necessario.»');
    assert.deepEqual(tappe.children.map(voce => voce.textContent), ['Creata', 'Presa in carico', 'In programmazione', 'Annullata']);
    assert.equal(sezione.textContent, 'Appuntamento che non vale più');
    assert.equal(appuntamento.querySelector('.pannello-giorno').textContent, '28');
    assert.equal(appuntamento.querySelector('strong').textContent, 'sabato 28 nov 2026, 17:36');
    assert.match(appuntamento.textContent, /Sportello demo – Magliano Vetere/);
    assert.deepEqual(dati.children.map(coppia => coppia.textContent), ['Inviata20 nov 2026, 16:36', 'ErogatoreSportello demo']);
});

test('chi non vede i dati riservati legge il pannello senza motivo, OPT e tappe; l’annullamento automatico lo dice', t => {
    installaDocumento(t);
    const blocchi = corpoAnnullamento(riepilogo(1, {
        motivo: null, optRichiedente: null, statoPrimaAnnullamento: null, tappa: null, autore: 'AUTOMATICO', tipoDestinatario: 'PERSONA',
        appuntamento: { dataOra: '2026-11-28T16:36:00Z', luogo: null, aDistanza: true }
    }));
    assert.deepEqual(blocchi.map(blocco => blocco.className),
        ['pannello-fatti', 'pannello-esito', 'pannello-sezione', 'pannello-appuntamento', 'pannello-dati']);
    assert.deepEqual(blocchi[0].children.map(voce => voce.textContent), ['Magliano Vetere (SA)', 'Persona']);
    assert.equal(blocchi[1].querySelector('.pannello-esito-titolo').textContent, 'Annullata automaticamente il 21 nov alle 00:36');
    assert.equal(blocchi[1].querySelector('.pannello-esito-testo'), null);
    assert.match(blocchi[3].textContent, /A distanza/);
});

test('l’elenco mostra i conteggi sulle pillole e sulla scheda; la pillola sceglie il filtro chiesto al server', async t => {
    const { contenitore, scheda, elenco, chiamate } = costruisci(t, [
        avviso(1), avviso(2, { appuntamentoIl: '2026-11-28T16:36:00Z' }), avviso(3, { lettaIl: '2026-11-23T08:00:00Z' })
    ]);
    await elenco.carica();
    assert.equal(contenitore.querySelector('input').placeholder, 'Misura o comune', 'solo il Banco cerca per OPT');
    assert.deepEqual(chiamate, ['GET /api/avvisi/annullamenti?pagina=0']);
    assert.equal(righe(contenitore).length, 2);
    assert.equal(pillola(contenitore, 'Tutti').textContent, 'Tutti3');
    assert.equal(pillola(contenitore, 'Da leggere').textContent, 'Da leggere2');
    assert.equal(pillola(contenitore, 'Con appuntamento perso').textContent, 'Con appuntamento perso1');
    assert.equal(scheda.querySelector('.contatore-notifiche').textContent, '22 avvisi da leggere');

    await pillola(contenitore, 'Con appuntamento perso').dispatch('click');
    await attendi();
    assert.equal(chiamate.at(-1), 'GET /api/avvisi/annullamenti?pagina=0&filtro=appuntamento-perso');
});

test('con una ricerca i conteggi valgono per i risultati e la scheda conserva quelli di tutto l’elenco', async t => {
    const { contenitore, scheda, elenco } = costruisci(t, [avviso(1), avviso(2)], {
        area: 'banco', conteggi: { tutti: 1, daLeggere: 1, appuntamentoPerso: 0 }
    });
    assert.equal(contenitore.querySelector('input').placeholder, 'Misura, comune o OPT');
    contenitore.querySelector('input').value = 'caserta';
    await elenco.carica();
    assert.equal(pillola(contenitore, 'Da leggere').textContent, 'Da leggere1');
    assert.equal(scheda.querySelector('.contatore-notifiche'), null, 'il contatore della scheda non segue la ricerca');
});

test('aprire un avviso mostra il riepilogo, lo segna letto una volta e aggiorna pallino, conteggi e campanella', async t => {
    const { documento, vista, contenitore, scheda, elenco, chiamate } = costruisci(t, [avviso(1), avviso(2)]);
    await elenco.carica();
    const [prima] = righe(contenitore);
    prima.dispatchEvent({ type: 'click' });
    prima.dispatchEvent({ type: 'click' });
    const pannello = pannelloDi(vista);
    assert.ok(pannello.open);
    assert.ok(vista.classList.contains('con-pannello'), 'sullo schermo largo il pannello affianca l’elenco');
    assert.equal(prima.getAttribute('aria-current'), 'true');
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura 1');
    assert.match(pannello.querySelector('.pannello-contenuto').textContent, /Caricamento del dettaglio/);

    await attendi();
    assert.match(pannello.querySelector('.pannello-esito-titolo').textContent, /Annullata dall’OPT/);
    assert.deepEqual(chiamate.filter(chiamata => chiamata.startsWith('POST')), ['POST /api/notifiche/a1/lettura'],
        'un doppio clic registra la lettura una volta');
    assert.equal(prima.querySelector('.riga-punto').dataset.punto, undefined);
    assert.ok(!prima.classList.contains('riga-evidente'));
    assert.equal(pillola(contenitore, 'Da leggere').textContent, 'Da leggere1');
    assert.equal(scheda.querySelector('.contatore-notifiche').textContent, '11 avviso da leggere');
    assert.deepEqual(documento.eventi, [NOTIFICHE_LETTE]);
    const link = pannello.querySelector('.pannello-piede a');
    assert.equal(link.href, '/richieste/r1?da=avvisi');

    pannello.close();
    await prima.dispatch('click');
    await attendi();
    assert.equal(chiamate.filter(chiamata => chiamata.endsWith('/annullamento')).length, 1, 'il riepilogo letto resta');
    assert.equal(chiamate.filter(chiamata => chiamata.startsWith('POST')).length, 1, 'un avviso letto non si rilegge');
    assert.match(pannello.querySelector('.pannello-esito-titolo').textContent, /Annullata dall’OPT/,
        'il riepilogo noto compare subito');
});

test('«Successivo» apre la riga seguente, passa alla pagina dopo e si ferma sull’ultimo avviso', async t => {
    const { vista, contenitore, elenco, chiamate } = costruisci(t, [avviso(1), avviso(2), avviso(3)]);
    await elenco.carica();
    await righe(contenitore)[1].dispatch('click');
    await attendi();
    const pannello = pannelloDi(vista);
    const successivo = () => pannello.querySelector('.pannello-piede button');
    assert.equal(successivo().disabled, false);

    await successivo().dispatch('click');
    await attendi();
    assert.ok(chiamate.includes('GET /api/avvisi/annullamenti?pagina=1'));
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura 3');
    assert.equal(righe(contenitore)[0].getAttribute('aria-current'), 'true');
    assert.equal(successivo().disabled, true, 'dopo l’ultimo avviso non c’è altro da aprire');
});

test('un riepilogo negato non si riprova; uno non arrivato offre «Riprova»', async t => {
    const ostacoli = { r1: () => Object.assign(new Error('Vietato'), { stato: 403 }) };
    let guasto = true;
    ostacoli.r2 = () => (guasto ? Object.assign(new Error('Non disponibile'), { stato: 503 }) : null);
    const { vista, contenitore, elenco, chiamate } = costruisci(t, [avviso(1), avviso(2)], { errori: ostacoli });
    t.mock.method(console, 'error', () => {});
    t.mock.method(console, 'warn', () => {});
    await elenco.carica();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    const pannello = pannelloDi(vista);
    const contenuto = () => pannello.querySelector('.pannello-contenuto');
    assert.match(contenuto().textContent, /non è più consultabile/);
    assert.equal(contenuto().querySelector('button'), null);

    await righe(contenitore)[1].dispatch('click');
    await attendi();
    assert.match(contenuto().textContent, /Dettaglio non disponibile/);
    guasto = false;
    delete ostacoli.r2;
    await contenuto().querySelector('button').dispatch('click');
    await attendi();
    assert.match(pannello.querySelector('.pannello-esito-titolo').textContent, /Annullata/);
    assert.equal(chiamate.filter(chiamata => chiamata === 'GET /api/richieste/r2/annullamento').length, 2);
});
