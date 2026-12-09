/*
 * #366 · Quadro del trimestre del Banco: righe dei totali nell'ordine del modello, stato e sottotitolo di ogni invio,
 * prima lettura quando la sezione si vede, scelta tra operatori e OPT e pannello di una scheda. Il DOM è quello del
 * frammento di banco/dashboard.html, ridotto ai nodi che il codice cerca. Dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import {
    initMonitoraggioBanco, righeTotali, sottotitoloInvio, statoInvio
} from '../../main/resources/static/js/monitoraggio-banco.js';

const TRIMESTRE = '/api/monitoraggio/trimestri/2026/3';
const SCHEDA = '00000000-0000-4000-8000-000000000366';
const RIEPILOGO = {
    trimestre: { anno: 2026, numero: 3 },
    operatori: { ricevute: 3, attese: 4, voci: { NUCLEI_INCONTRATI: 24, DONNE: 31, UOMINI: 27, ETA_DA_65: 8 } },
    opt: { ricevute: 1, attese: 2, voci: { NUCLEI_INCONTRATI: 10, DONNE: 5, UOMINI: 4 } },
    tipologie: [
        { tipologia: 'ASSISTENTE_SOCIALE', schede: 2, ore: 250.5, costo: 4609.2 },
        { tipologia: 'PSICOLOGO', schede: 1, ore: 40, costo: 1000 }
    ]
};
const MARCO = { id: '00000000-0000-4000-8000-000000000551', nome: 'Marco Esposito', riferimento: 'ESTERNO_PAGATO_BANCO',
    omonimo: false, tipologia: 'ASSISTENTE_SOCIALE', schedaId: SCHEDA, inviataIl: '2026-10-05T08:30:00Z',
    rettificataIl: null };
const ANNA = { id: '00000000-0000-4000-8000-000000000552', nome: 'Anna Russo', riferimento: 'INTERNO_BANCO',
    omonimo: false, tipologia: null, schedaId: null, inviataIl: null, rettificataIl: null };
const OPT_A = { id: '00000000-0000-4000-8000-000000000553', nome: 'OPT sintetica A', riferimento: 'OPT-0042',
    omonimo: false, tipologia: null, schedaId: null, inviataIl: null, rettificataIl: null };

const attendi = async () => { for (let i = 0; i < 8; i++) await new Promise(setImmediate); };

test('i totali seguono il modello, con il totale dei destinatari dopo donne e uomini e zero per le voci mancanti', () => {
    const righe = righeTotali(RIEPILOGO);
    assert.deepEqual(righe.filter(({ tipo }) => tipo === 'gruppo').map(({ titolo }) => titolo),
        ['Nuclei familiari', 'Destinatari finali', 'Età', 'Di cui']);
    assert.equal(righe.length, 4 + 13 + 1);
    assert.deepEqual(righe[1], { tipo: 'voce', etichetta: 'Incontrati', operatori: 24, opt: 10 });
    const totale = righe.find(({ tipo }) => tipo === 'tot');
    assert.deepEqual(totale, { tipo: 'tot', etichetta: 'Totale', operatori: 58, opt: 9 });
    assert.equal(righe[righe.indexOf(totale) - 1].etichetta, 'Uomini');
    assert.deepEqual(righe.at(-1), { tipo: 'voce', etichetta: 'Senza dimora', operatori: 0, opt: 0 });
    assert.equal(righeTotali({ operatori: null, opt: undefined }).find(({ tipo }) => tipo === 'tot').operatori, 0);
});

test('ogni invio è da inviare, inviato o rettificato', () => {
    assert.deepEqual(statoInvio(ANNA), { stato: 'manca', etichetta: 'Da inviare' });
    assert.deepEqual(statoInvio(MARCO), { stato: 'ok', etichetta: 'Inviata' });
    assert.deepEqual(statoInvio({ ...MARCO, rettificataIl: '2026-10-20T09:00:00Z' }), { stato: 'rett', etichetta: 'Rettificata' });
});

test('sotto il nome: la tipologia o, senza scheda e tra omonimi, il rapporto con il Banco; per le OPT il codice', () => {
    assert.equal(sottotitoloInvio(MARCO, 'operatori'), 'Assistente sociale · 5 ottobre 2026');
    assert.equal(sottotitoloInvio({ ...MARCO, omonimo: true }, 'operatori'),
        'Assistente sociale · Esterno pagato dal Banco · 5 ottobre 2026');
    assert.equal(sottotitoloInvio(ANNA, 'operatori'), 'Interno del Banco');
    assert.equal(sottotitoloInvio({ ...MARCO, rettificataIl: '2026-10-20T22:30:00Z' }, 'operatori'),
        'Assistente sociale · 21 ottobre 2026', 'conta l’ultimo invio, nel giorno di Roma');
    assert.equal(sottotitoloInvio(OPT_A, 'opt'), 'OPT-0042');
});

/** Il quadro del Banco con i soli nodi che il codice cerca; il server risponde per indirizzo. */
function quadroBanco(t) {
    const conDato = (tag, dati = {}, proprieta = {}) => {
        const nodo = Object.assign(new NodoFinto(tag), proprieta);
        Object.assign(nodo.dataset, dati);
        return nodo;
    };
    const tabella = id => {
        const nodo = new NodoFinto('table', { id });
        nodo.append(new NodoFinto('tbody'));
        return nodo;
    };
    const radice = new NodoFinto('div', { id: 'monitoraggio-banco' });
    const titolo = new NodoFinto('h2', { id: 'monitoraggio-titolo' });
    const periodo = new NodoFinto('select', { id: 'monitoraggio-periodo' });
    const esito = new NodoFinto('p', { id: 'monitoraggio-esito' });
    const invii = new NodoFinto('div', { id: 'monitoraggio-invii' });
    const segmenti = new NodoFinto('div', { classe: 'segmenti' });
    segmenti.append(conDato('button', { tipo: 'operatori' }), conDato('button', { tipo: 'opt' }));
    const kpi = new NodoFinto('dl', { classe: 'kpi' });
    for (const chiave of ['OPERATORE', 'OPT']) {
        kpi.append(conDato('span', { kpi: chiave }), conDato('i', { avanz: chiave }, { style: {} }));
    }
    kpi.append(conDato('span', { kpi: 'costo' }));
    radice.append(titolo, conDato('p', { monMesi: '' }), periodo, conDato('a', { scaricaTotali: '' }),
        conDato('a', { scaricaTutte: '' }), esito, kpi, tabella('monitoraggio-totali'), tabella('monitoraggio-tipologie'),
        conDato('a', { promemoria: '' }), segmenti, invii);
    const pannello = new NodoFinto('dialog', { id: 'monitoraggio-scheda' });
    pannello.append(conDato('p', { pannelloTipo: '' }), new NodoFinto('h2', { id: 'monitoraggio-scheda-nome' }),
        conDato('span', { pannelloStato: '' }), conDato('div', { pannelloCorpo: '' }), conDato('a', { pannelloScarica: '' }));
    const sezione = new NodoFinto('section', { id: 'rendicontazione' });
    const perId = new Map([radice, titolo, periodo, esito, invii, pannello, sezione].map(nodo => [nodo.id, nodo]));
    const ascoltatori = new Map();
    const documento = {
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        querySelector: () => null,
        body: new NodoFinto('body'),
        activeElement: null,
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        dispatchEvent: evento => { for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento); return true; }
    };
    const chiamate = [];
    const originali = Object.fromEntries(['document', 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async url => {
            chiamate.push(url);
            const indirizzo = new URL(url, 'https://picus.test');
            if (indirizzo.pathname === TRIMESTRE) return Response.json(RIEPILOGO);
            if (indirizzo.pathname === `${TRIMESTRE}/invii`) {
                const elementi = indirizzo.searchParams.get('tipo') === 'opt' ? [OPT_A] : [MARCO, ANNA];
                return Response.json({ elementi, pagina: 0, dimensione: 20, totale: elementi.length });
            }
            if (indirizzo.pathname === `/api/monitoraggio/schede/${SCHEDA}`) {
                return Response.json({ id: SCHEDA, tipo: 'OPERATORE', trimestre: RIEPILOGO.trimestre, anagrafica: null,
                    inquadramento: null, ore: null, attivita: { destinatari: { donne: 31, uomini: 27 } } });
            }
            return Response.json({ messaggio: 'Non trovato' }, { status: 404 });
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    initMonitoraggioBanco(documento);
    return {
        radice, titolo, periodo, invii, pannello, chiamate,
        nodo: selettore => radice.querySelector(selettore),
        mostra: async () => {
            pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: sezione }, documento);
            await attendi();
        }
    };
}

const testi = nodo => nodo.children.map(figlio => figlio.children.map(cella => cella.textContent));

test('il quadro si legge quando la sezione si vede, con totali, avanzamento, costo e chi ha inviato', async t => {
    const quadro = quadroBanco(t);
    assert.equal(quadro.periodo.children.at(-1).value, '2020-1', 'il Banco può consultare lo storico dal 2020');
    assert.deepEqual(quadro.chiamate, []);
    quadro.periodo.value = '2026-3';

    await quadro.mostra();
    assert.deepEqual(quadro.chiamate.map(url => new URL(url, 'https://picus.test').pathname).sort(),
        [TRIMESTRE, `${TRIMESTRE}/invii`]);
    assert.equal(new URL(quadro.chiamate.find(url => url.includes('/invii')), 'https://picus.test').searchParams.get('tipo'),
        'operatori');
    assert.equal(quadro.titolo.textContent, '3º trimestre 2026');
    assert.equal(quadro.nodo('[data-mon-mesi]').textContent, 'Luglio, agosto e settembre');
    assert.equal(quadro.nodo('[data-scarica-totali]').href, `${TRIMESTRE}/totali.xlsx`);
    assert.equal(quadro.nodo('[data-scarica-tutte]').href, `${TRIMESTRE}/schede.zip`);
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '3 di 4');
    assert.equal(quadro.nodo('[data-avanz="OPERATORE"]').style.width, '75%');
    assert.equal(quadro.nodo('[data-avanz="OPT"]').style.width, '50%');
    assert.equal(quadro.nodo('[data-kpi="costo"]').textContent, '290,5 ore · 5.609,20 €');
    assert.equal(quadro.nodo('.segmenti [data-tipo="opt"]').textContent, 'OPT · 1 di 2');

    const totali = testi(quadro.nodo('#monitoraggio-totali tbody'));
    assert.deepEqual(totali[1], ['Incontrati', '24', '10', '34']);
    assert.deepEqual(totali.find(([nome]) => nome === 'Totale'), ['Totale', '58', '9', '67']);
    assert.deepEqual(testi(quadro.nodo('#monitoraggio-tipologie tbody')), [
        ['Assistente sociale2 schede', '250,5', '4.609,20 €'], ['Psicologo1 scheda', '40', '1.000,00 €'],
        ['Totale', '290,5', '5.609,20 €']]);

    const righe = quadro.invii.querySelectorAll('.mon-invio');
    assert.deepEqual(righe.map(riga => riga.querySelector('.chip').textContent), ['Inviata', 'Da inviare']);
    assert.equal(righe[0].querySelector('a').href, `/api/monitoraggio/schede/${SCHEDA}/excel`);
    assert.equal(righe[1].querySelector('.riga-apri'), null, 'chi non ha inviato non ha una scheda da aprire');
});

test('le OPT si scelgono dal segmento, e il pannello di una scheda si apre con le sue voci', async t => {
    const quadro = quadroBanco(t);
    quadro.periodo.value = '2026-3';
    await quadro.mostra();

    await quadro.invii.querySelector('.riga-apri').dispatch('click');
    await attendi();
    assert.ok(quadro.pannello.open);
    assert.ok(quadro.chiamate.includes(`/api/monitoraggio/schede/${SCHEDA}`));
    assert.equal(quadro.pannello.querySelector('#monitoraggio-scheda-nome').textContent, 'Marco Esposito');
    assert.equal(quadro.pannello.querySelector('[data-pannello-tipo]').textContent, 'Scheda operatore · 3º trimestre 2026');
    assert.equal(quadro.pannello.querySelector('[data-pannello-stato]').textContent, 'Inviata il 5 ottobre 2026');
    const corpo = quadro.pannello.querySelector('[data-pannello-corpo]');
    assert.deepEqual(corpo.children.map(blocco => blocco.children[0].textContent),
        ['Nuclei familiari', 'Destinatari finali', 'Età', 'Di cui']);

    const opt = quadro.nodo('.segmenti [data-tipo="opt"]');
    await opt.dispatch('click');
    await attendi();
    assert.equal(opt.getAttribute('aria-pressed'), 'true');
    assert.equal(quadro.nodo('.segmenti [data-tipo="operatori"]').getAttribute('aria-pressed'), 'false');
    const ultima = new URL(quadro.chiamate.at(-1), 'https://picus.test');
    assert.equal(ultima.pathname, `${TRIMESTRE}/invii`);
    assert.equal(ultima.searchParams.get('tipo'), 'opt');
    const righe = quadro.invii.querySelectorAll('.mon-invio');
    assert.equal(righe.length, 1);
    assert.equal(righe[0].querySelector('.picus-meta').textContent, 'OPT-0042');
});
