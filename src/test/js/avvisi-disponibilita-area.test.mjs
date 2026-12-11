/**
 * Richieste di disponibilità ricevute da OPT e operatori: le domande aperte con «Sono disponibile» e «Non disponibile»
 * nella riga, le altre in righe compatte sotto «Già risposte». Un contatto ritirato mostra l'ora del ritiro e, se
 * l'erogatore ha risposto dopo, che quella risposta non è stata registrata (#334).
 *
 * Il modulo gira su un DOM minimo; fetch restituisce gli avvisi, il dettaglio dei contatti, i nomi dei comuni e
 * l'esito della risposta. Ogni test usa contatti suoi: la lettura degli avvisi ricorda i contatti già risposti.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { prossimoGiro, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';

const avviso = (tipo, contattoId, registratoIl) => ({ id: tipo + '-' + contattoId, tipo, richiestaId: 'r-' + contattoId, contattoId, registratoIl });
const dettaglio = (id, esito, { inviatoIl = '2026-10-01T08:00:00Z', assegnato = false, rispondibile = esito === 'IN_ATTESA', tipo = 'PERSONA' } = {}) => ({
    contatto: { id, richiestaId: 'r-' + id, erogatoreId: 'erogatore', ambito: 'STESSO_COMUNE', esito, inviatoIl },
    misuraId: 1, nomeMisura: 'Ascolto ' + id, tipoDestinatario: tipo, comuneCodice: 'napoli', rispondibile, assegnato
});

function installaDocumento(t) {
    const body = new NodoFinto('body');
    const conteggio = new NodoFinto('span');
    conteggio.dataset = { conteggio: 'assegnazioni' };
    const box = new NodoFinto('div', { id: 'assegnazioni', classe: 'picus-list' });
    const stato = new NodoFinto('p', { id: 'stato-disponibilita' });
    const badge = new NodoFinto('span', { id: 'contatore-disponibilita' });
    const attesa = new NodoFinto('span', { id: 'attesa-disponibilita' });
    body.append(conteggio, stato, box, badge, attesa);
    const doc = {
        body,
        activeElement: null,
        addEventListener() {},
        getElementById: id => body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    };
    // Le opzioni della dimensione di pagina nell'elenco.
    const Option = function Option(testo, valore) { return Object.assign(new NodoFinto('option'), { textContent: testo, value: valore }); };
    sostituisciGlobali(t, { document: doc, Option });
    return { doc, box, stato, badge, conteggio };
}

/**
 * fetch finto: avvisi e contatti come li dà il server; `risposte` registra i POST delle risposte. `attendi` trattiene
 * la risposta di una lettura dei contatti già fatta: il server l'ha letta prima, arriva dopo.
 */
function serverFinto(t, { avvisi, contatti, risposta, attendi = () => {} }) {
    const risposte = [];
    const stato = new Map(contatti.map(contatto => [contatto.contatto.id, contatto]));
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        if (url === '/api/avvisi') return Response.json(avvisi);
        if (url === '/api/catalogo/comuni') return Response.json([{ codice: 'napoli', nome: 'Napoli' }]);
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        if (url.startsWith('/api/contatti-disponibilita?ids=')) {
            const letti = decodeURIComponent(url.split('?ids=')[1]).split(',').map(id => stato.get(id));
            await attendi();
            return Response.json(letti);
        }
        const trovato = url.match(/^\/api\/contatti-disponibilita\/([^/]+)\/risposta$/);
        if (trovato) {
            const corpo = JSON.parse(opzioni.body);
            risposte.push({ id: trovato[1], ...corpo });
            if (risposta) return risposta(trovato[1], corpo);
            const aggiornato = dettaglio(trovato[1], corpo.disponibile ? 'DISPONIBILE' : 'NON_DISPONIBILE');
            stato.set(trovato[1], aggiornato);
            return Response.json(aggiornato.contatto);
        }
        throw new Error('Lettura inattesa: ' + url);
    });
    return risposte;
}

let giro = 0;
/** Ogni test ha il suo modulo: l'elenco non ricorda la firma dell'elenco mostrato da un altro test. */
const modulo = () => import('../../main/resources/static/js/avvisi-disponibilita-area.js?giro=' + ++giro);
const testi = nodo => nodo.discendenti().map(figlio => figlio.textContent);

test('le domande aperte hanno le due risposte nella riga; le altre stanno sotto «Già risposte», dalla più recente', async t => {
    const { box, conteggio, badge } = installaDocumento(t);
    serverFinto(t, {
        avvisi: [
            avviso('RICHIESTA_DISPONIBILITA', 'a1', '2026-10-03T08:00:00Z'),
            avviso('RICHIESTA_DISPONIBILITA', 'a2', '2026-10-01T08:00:00Z'),
            avviso('RICHIESTA_DISPONIBILITA', 'a3', '2026-10-02T08:00:00Z'),
            avviso('RICHIESTA_DISPONIBILITA', 'a4', '2026-10-04T08:00:00Z')
        ],
        contatti: [
            dettaglio('a1', 'IN_ATTESA', { inviatoIl: '2026-10-03T08:00:00Z', tipo: 'NUCLEO' }),
            dettaglio('a2', 'DISPONIBILE', { inviatoIl: '2026-10-01T08:00:00Z', assegnato: true }),
            dettaglio('a3', 'NON_DISPONIBILE', { inviatoIl: '2026-10-02T08:00:00Z' }),
            dettaglio('a4', 'DISPONIBILE', { inviatoIl: '2026-10-04T08:00:00Z' })
        ]
    });
    const { caricaAvvisi } = await modulo();

    await caricaAvvisi();

    assert.equal(conteggio.textContent, '4');
    assert.equal(badge.textContent, '1', 'il contatore conta solo le domande a cui rispondere');
    const [domanda] = box.querySelectorAll('.domanda-disponibilita');
    assert.equal(box.querySelectorAll('.domanda-disponibilita').length, 1);
    assert.equal(domanda.querySelector('.domanda-titolo').href, '/richieste/contatti/a1?da=assegnazioni');
    assert.match(domanda.querySelector('.domanda-sotto').textContent, /^Napoli · Nucleo familiare · chiesta il 3 ott alle 10:00$/);
    const pulsanti = domanda.querySelectorAll('button');
    assert.deepEqual(pulsanti.map(p => [p.textContent, p.dataset.disponibile]), [['Sono disponibile', 'true'], ['Non disponibile', 'false']]);

    const righe = box.querySelectorAll('.risposta-disponibilita');
    assert.deepEqual(righe.map(riga => riga.querySelector('strong').textContent), ['Ascolto a4', 'Ascolto a3', 'Ascolto a2']);
    assert.deepEqual(righe.map(riga => riga.querySelector('.risposta-stato').textContent),
        ['Disponibile', 'Non disponibile', 'Disponibile · assegnata a te']);
    assert.deepEqual(righe.map(riga => riga.querySelector('.risposta-punto').dataset.punto), ['ok', 'no', 'ok']);
    assert.equal(righe[2].href, '/richieste/r-a2?da=assegnazioni', 'la richiesta assegnata apre la pratica');
    assert.equal(righe[0].href, '/richieste/contatti/a4?da=assegnazioni', 'le altre aprono il contatto');
    assert.ok(testi(box).includes('Da rispondere'));
    assert.ok(testi(box).includes('Già risposte'));
});

test('il contatto ritirato mostra la data del ritiro e la risposta arrivata dopo, non registrata', async t => {
    const { box } = installaDocumento(t);
    serverFinto(t, {
        avvisi: [
            avviso('RICHIESTA_DISPONIBILITA', 'b1', '2026-10-01T08:00:00Z'),
            avviso('CONTATTO_RITIRATO', 'b1', '2026-10-02T09:15:00Z'),
            avviso('RISPOSTA_TARDIVA', 'b1', '2026-10-02T10:40:00Z'),
            avviso('RICHIESTA_DISPONIBILITA', 'b2', '2026-10-01T08:30:00Z'),
            avviso('CONTATTO_RITIRATO', 'b2', '2026-10-05T11:00:00Z')
        ],
        contatti: [dettaglio('b1', 'RITIRATO'), dettaglio('b2', 'RITIRATO')]
    });
    const { caricaAvvisi } = await modulo();

    await caricaAvvisi();

    assert.equal(box.querySelectorAll('.domanda-disponibilita').length, 0);
    assert.equal(box.querySelectorAll('button').filter(p => p.dataset.disponibile).length, 0, 'niente da rispondere');
    const righe = box.querySelectorAll('.risposta-disponibilita');
    const perTitolo = Object.fromEntries(righe.map(riga => [riga.querySelector('strong').textContent, riga]));
    assert.equal(perTitolo['Ascolto b1'].querySelector('.risposta-stato').textContent, 'Ritirata dal Banco');
    assert.equal(perTitolo['Ascolto b1'].querySelector('time').dateTime, '2026-10-02T09:15:00Z');
    assert.ok(testi(perTitolo['Ascolto b1']).includes('Hai risposto dopo il ritiro: la risposta non è stata registrata.'));
    assert.equal(perTitolo['Ascolto b2'].querySelector('time').dateTime, '2026-10-05T11:00:00Z');
    assert.equal(testi(perTitolo['Ascolto b2']).some(testo => /dopo il ritiro/.test(testo)), false);
});

test('«Sono disponibile» invia la risposta, sposta la domanda tra le risposte e lo dice', async t => {
    const { box, stato, doc, badge } = installaDocumento(t);
    const risposte = serverFinto(t, {
        avvisi: [avviso('RICHIESTA_DISPONIBILITA', 'c1', '2026-10-01T08:00:00Z')],
        contatti: [dettaglio('c1', 'IN_ATTESA')]
    });
    const { caricaAvvisi } = await modulo();
    await caricaAvvisi();
    const [si] = box.querySelectorAll('.domanda-disponibilita button');

    await si.dispatch('click');
    await prossimoGiro();
    await caricaAvvisi();

    assert.deepEqual(risposte, [{ id: 'c1', disponibile: true }]);
    assert.equal(stato.textContent, 'Hai comunicato la tua disponibilità.');
    assert.equal(box.querySelectorAll('.domanda-disponibilita').length, 0);
    const [riga] = box.querySelectorAll('.risposta-disponibilita');
    assert.equal(riga.querySelector('.risposta-stato').textContent, 'Disponibile');
    assert.equal(badge.hidden, true, 'nessuna domanda in attesa');
    assert.equal(doc.activeElement?.id, 'titolo-risposte', 'il fuoco va al titolo delle risposte');
});

test('dopo una risposta il fuoco va alla domanda che prende il suo posto, senza far saltare la pagina', async t => {
    const { box, doc } = installaDocumento(t);
    serverFinto(t, {
        avvisi: ['k1', 'k2', 'k3'].map((id, i) => avviso('RICHIESTA_DISPONIBILITA', id, `2026-10-0${i + 1}T08:00:00Z`)),
        contatti: ['k1', 'k2', 'k3'].map((id, i) => dettaglio(id, 'IN_ATTESA', { inviatoIl: `2026-10-0${i + 1}T08:00:00Z` }))
    });
    const { caricaAvvisi } = await modulo();
    await caricaAvvisi();
    const titoloDi = id => box.querySelector(`[data-contatto="${id}"] .domanda-titolo`);
    // Le righe si ridisegnano a ogni lettura: si osservano focus e scorrimento di tutti i nodi.
    const fuochi = [];
    const scorrimenti = [];
    const focus = NodoFinto.prototype.focus;
    t.mock.method(NodoFinto.prototype, 'focus', function (opzioni) { fuochi.push([this.textContent, opzioni]); focus.call(this); });
    t.mock.method(NodoFinto.prototype, 'scrollIntoView', function (opzioni) { scorrimenti.push([this.textContent, opzioni]); });
    const rispondiA = async (id, indice) => {
        await box.querySelector(`[data-contatto="${id}"]`).querySelectorAll('button')[indice].dispatch('click');
        await prossimoGiro();
    };

    // k2 è in mezzo: il suo posto lo prende k3.
    await rispondiA('k2', 0);
    assert.equal(doc.activeElement, titoloDi('k3'), 'il fuoco va alla domanda successiva');

    // k3 è l'ultima: resta la precedente.
    await rispondiA('k3', 1);
    assert.equal(doc.activeElement, titoloDi('k1'), 'senza una successiva il fuoco va alla precedente');
    assert.deepEqual(fuochi, [['Ascolto k3', { preventScroll: true }], ['Ascolto k1', { preventScroll: true }]]);
    assert.deepEqual(scorrimenti, [['Ascolto k3', { block: 'nearest' }], ['Ascolto k1', { block: 'nearest' }]],
        'la domanda resta in vista, senza salti');

    // Nessuna domanda aperta: il titolo delle risposte.
    await rispondiA('k1', 0);
    assert.equal(doc.activeElement?.id, 'titolo-risposte');
});

test('la risposta arrivata durante il polling non viene coperta dalla lettura partita prima', async t => {
    const { box, doc } = installaDocumento(t);
    let trattenuta = null;
    serverFinto(t, {
        avvisi: [avviso('RICHIESTA_DISPONIBILITA', 'g1', '2026-10-01T08:00:00Z')],
        contatti: [dettaglio('g1', 'IN_ATTESA')],
        attendi: () => trattenuta
    });
    const { caricaAvvisi } = await modulo();
    await caricaAvvisi();
    // Il polling legge «In attesa», ma la sua risposta arriva solo dopo che la POST ha salvato «Disponibile».
    const { risposta: letturaTrattenuta, consegna: rilascia } = rispostaInSospeso();
    trattenuta = letturaTrattenuta;
    const polling = caricaAvvisi();
    await prossimoGiro();
    const [si] = box.querySelectorAll('.domanda-disponibilita button');
    const risposta = si.dispatch('click');
    await prossimoGiro();
    trattenuta = null;
    rilascia();
    await Promise.all([polling, risposta]);

    assert.equal(box.querySelectorAll('.domanda-disponibilita').length, 0, 'la domanda non resta con i pulsanti spenti');
    const [riga] = box.querySelectorAll('.risposta-disponibilita');
    assert.equal(riga.querySelector('.risposta-stato').textContent, 'Disponibile');
    assert.equal(doc.activeElement?.id, 'titolo-risposte', 'il fuoco va al titolo delle risposte');
});

test('una risposta «Disponibile» assegnata dopo dal Banco diventa «assegnata a te» e apre la pratica', async t => {
    const { box } = installaDocumento(t);
    const disponibile = dettaglio('h1', 'DISPONIBILE');
    serverFinto(t, { avvisi: [avviso('RICHIESTA_DISPONIBILITA', 'h1', '2026-10-01T08:00:00Z')], contatti: [disponibile] });
    const { caricaAvvisi } = await modulo();
    await caricaAvvisi();
    const prima = box.querySelector('.risposta-disponibilita');
    assert.equal(prima.querySelector('.risposta-stato').textContent, 'Disponibile');
    assert.equal(prima.href, '/richieste/contatti/h1?da=assegnazioni');

    disponibile.assegnato = true;
    await caricaAvvisi();

    const dopo = box.querySelector('.risposta-disponibilita');
    assert.equal(dopo.querySelector('.risposta-stato').textContent, 'Disponibile · assegnata a te');
    assert.equal(dopo.href, '/richieste/r-h1?da=assegnazioni', 'la riga apre la pratica assegnata');
});

test('«Non disponibile» rifiutato con 409 lo spiega nella riga e rilegge l\'elenco', async t => {
    const { box } = installaDocumento(t);
    const risposte = serverFinto(t, {
        avvisi: [avviso('RICHIESTA_DISPONIBILITA', 'd1', '2026-10-01T08:00:00Z')],
        contatti: [dettaglio('d1', 'IN_ATTESA')],
        risposta: () => Response.json({ codice: 'CONFLICT', messaggio: 'Contatto chiuso' }, { status: 409 })
    });
    const { caricaAvvisi } = await modulo();
    await caricaAvvisi();
    const riga = box.querySelector('.domanda-disponibilita');
    const no = riga.querySelectorAll('button')[1];

    await no.dispatch('click');

    assert.deepEqual(risposte, [{ id: 'd1', disponibile: false }]);
    const esito = riga.querySelector('.domanda-esito');
    assert.equal(esito.hidden, false);
    assert.match(esito.textContent, /^Non serve più una risposta/);
});

test('un errore di rete lascia la domanda al suo posto con i pulsanti di nuovo attivi', async t => {
    const { box } = installaDocumento(t);
    serverFinto(t, {
        avvisi: [avviso('RICHIESTA_DISPONIBILITA', 'e1', '2026-10-01T08:00:00Z')],
        contatti: [dettaglio('e1', 'IN_ATTESA')],
        risposta: () => { throw new TypeError('Failed to fetch'); }
    });
    const { caricaAvvisi } = await modulo();
    await caricaAvvisi();
    const riga = box.querySelector('.domanda-disponibilita');
    const [si, no] = riga.querySelectorAll('button');

    await si.dispatch('click');

    assert.equal(si.disabled, false);
    assert.equal(no.disabled, false);
    assert.equal(riga.querySelector('.domanda-esito').textContent, 'Risposta non inviata: connessione interrotta. Riprova.');
    assert.equal(box.querySelectorAll('.domanda-disponibilita').length, 1);
});

test('senza contatti l\'elenco lo dice', async t => {
    const { box, conteggio } = installaDocumento(t);
    serverFinto(t, { avvisi: [], contatti: [] });
    const { caricaAvvisi } = await modulo();

    await caricaAvvisi();

    assert.deepEqual(testi(box), ['Nessuna richiesta di disponibilità ricevuta.']);
    assert.equal(conteggio.textContent, '');
});

test('quando è stata chiesta: oggi, ieri, poi la data con l\'articolo giusto, nel calendario di Roma', async () => {
    const { quandoChiesta } = await modulo();
    const adesso = new Date('2026-12-08T10:00:00Z');
    assert.equal(quandoChiesta('2026-12-07T23:30:00Z', adesso), 'chiesta oggi alle 00:30');
    assert.equal(quandoChiesta('2026-12-07T22:41:00Z', adesso), 'chiesta ieri alle 23:41');
    assert.equal(quandoChiesta('2026-12-03T09:00:00Z', adesso), 'chiesta il 3 dic alle 10:00');
    assert.equal(quandoChiesta('2026-11-08T09:00:00Z', adesso), 'chiesta l’8 nov alle 10:00');
    assert.equal(quandoChiesta('2026-11-11T09:00:00Z', adesso), 'chiesta l’11 nov alle 10:00');
    assert.equal(quandoChiesta(undefined, adesso), '');
});
