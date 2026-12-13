/*
 * #366, #472 · Quadro del trimestre del Banco: scelta di anno e trimestre, righe dei totali nell'ordine del modello,
 * stato e colonne di ogni invio, prima lettura quando la sezione si vede, scelta tra operatori e OPT, promemoria a chi
 * manca e pannello di una scheda. Il DOM è quello del frammento di banco/dashboard.html, ridotto ai nodi che il codice
 * cerca. Dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { ascoltatoriDocumento } from './supporto/ascoltatori-documento.mjs';
import { attendiGiri, sostituisciGlobale, sostituisciGlobali } from './supporto/ambiente.mjs';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import { GRUPPI } from '../../main/resources/static/js/scheda-voci.js';
import { indirizzoNotifica } from '../../main/resources/static/js/centro-notifiche.js';
import {
    anniProposti, colonneInvio, conteggioInVerifica, initMonitoraggioBanco, periodoAmmesso, periodoDaIndirizzo,
    righeTotali, statoInvio, trimestreConcluso, trimestreNellAnno
} from '../../main/resources/static/js/monitoraggio-banco.js';

const TRIMESTRE = '/api/monitoraggio/trimestri/2026/3';
/** Per il server, il 9 dicembre 2026, l'ultimo trimestre concluso è il terzo; il primo ammesso è del 2000. */
const ULTIMO = { anno: 2026, trimestre: 3 };
const PRIMO = { anno: 2000, trimestre: 1 };
const PERIODI = { anni: [2025, 2024], primo: { anno: 2000, numero: 1 }, ultimoConcluso: { anno: 2026, numero: 3 } };
const SCHEDA = '00000000-0000-4000-8000-000000000366';
const RIEPILOGO = {
    trimestre: { anno: 2026, numero: 3 },
    operatori: { ricevute: 3, attese: 4, voci: { NUCLEI_INCONTRATI: 24, DONNE: 31, UOMINI: 27, ETA_DA_65: 8 },
        destinatari: 58 },
    opt: { ricevute: 1, attese: 2, voci: { NUCLEI_INCONTRATI: 10, DONNE: 5, UOMINI: 4 }, destinatari: 9 },
    // Marco ha lavorato da assistente sociale e da psicologo: conta in entrambe le figure, una volta nelle schede.
    figure: [
        { figura: '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001', nome: 'Assistente sociale', schede: 2, ore: 250.5, costo: 4609.2 },
        { figura: '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002', nome: 'Psicologo', schede: 2, ore: 40, costo: 1000 }
    ],
    // Le somme le fa il server, con i decimali esatti: la pagina le mostra e basta.
    complessive: { schede: 3, ore: 290.5, costo: 5609.2 }
};
const MARCO = { id: '00000000-0000-4000-8000-000000000551', nome: 'Marco Esposito', riferimento: 'ESTERNO_PAGATO_BANCO',
    omonimo: false, figure: ['Assistente sociale', 'Psicologo'], schedaId: SCHEDA, inviataIl: '2026-10-05T08:30:00Z',
    rettificataIl: null };
const ANNA = { id: '00000000-0000-4000-8000-000000000552', nome: 'Anna Russo', riferimento: 'INTERNO_BANCO',
    omonimo: false, figure: [], schedaId: null, inviataIl: null, rettificataIl: null };
const OPT_A = { id: '00000000-0000-4000-8000-000000000553', nome: 'OPT sintetica A', riferimento: 'OPT-0042',
    omonimo: false, figure: [], schedaId: null, inviataIl: null, rettificataIl: null };

const attendi = () => attendiGiri(8);

test('una tabella dei totali per gruppo, nell’ordine del modello, con il totale dei destinatari e zero se manca', () => {
    const [nuclei, destinatari, eta, diCui] = GRUPPI.map(gruppo => righeTotali(RIEPILOGO, gruppo));
    assert.deepEqual([nuclei, destinatari, eta, diCui].map(righe => righe.length), [3, 3, 4, 4],
        'due tabelle da tre righe e due da quattro, affiancate a coppie');
    assert.deepEqual(nuclei[0], { tipo: 'voce', etichetta: 'Incontrati', operatori: 24, opt: 10 });
    assert.deepEqual(destinatari.map(({ etichetta }) => etichetta), ['Donne', 'Uomini', 'Totale']);
    assert.deepEqual(destinatari.at(-1), { tipo: 'tot', etichetta: 'Totale', operatori: 58, opt: 9 });
    assert.deepEqual(diCui.at(-1), { tipo: 'voce', etichetta: 'Senza dimora', operatori: 0, opt: 0 });
    assert.equal([nuclei, eta, diCui].flat().some(({ tipo }) => tipo !== 'voce'), false,
        'solo i destinatari hanno il totale');
    assert.equal(righeTotali({ operatori: null, opt: undefined }, GRUPPI[1]).at(-1).operatori, 0);
});

test('gli anni proposti sono quelli con schede più l’anno dell’ultimo trimestre concluso, dal più recente', () => {
    assert.deepEqual(anniProposti([2025, 2023], ULTIMO), [2026, 2025, 2023]);
    assert.deepEqual(anniProposti([], ULTIMO), [2026], 'senza schede resta l’anno dell’ultimo trimestre concluso');
    assert.deepEqual(anniProposti([2026, 2026, 2025], ULTIMO), [2026, 2025]);
    assert.deepEqual(anniProposti([2027, null, 2025.5], ULTIMO), [2026], 'niente anni futuri o non validi');
    assert.deepEqual(anniProposti(undefined, { anno: 2025, trimestre: 4 }), [2025]);
});

test('si scelgono solo i trimestri conclusi, e cambiando anno il trimestre resta se si può', () => {
    assert.equal(trimestreConcluso({ anno: 2026, numero: 3 }, ULTIMO), true);
    assert.equal(trimestreConcluso({ anno: 2026, numero: 4 }, ULTIMO), false, 'il trimestre in corso non è concluso');
    assert.equal(trimestreConcluso({ anno: 2025, numero: 4 }, ULTIMO), true);
    assert.equal(trimestreConcluso({ anno: 2027, numero: 1 }, ULTIMO), false);
    assert.deepEqual(trimestreNellAnno(2025, 4, ULTIMO), { anno: 2025, numero: 4 });
    assert.deepEqual(trimestreNellAnno(2026, 4, ULTIMO), { anno: 2026, numero: 3 }, 'dal 4º del 2025 al 2026: il 3º');
    assert.deepEqual(trimestreNellAnno(2026, 2, ULTIMO), { anno: 2026, numero: 2 });
});

test('ogni invio è da inviare, inviato o rettificato', () => {
    assert.deepEqual(statoInvio(ANNA), { stato: 'manca', etichetta: 'Da inviare' });
    assert.deepEqual(statoInvio(MARCO), { stato: 'ok', etichetta: 'Inviata' });
    assert.deepEqual(statoInvio({ ...MARCO, rettificataIl: '2026-10-20T09:00:00Z' }), { stato: 'rett', etichetta: 'Rettificata' });
});

test('colonne di un invio: rapporto con il Banco sotto il nome, figure professionali e giorno; per le OPT il codice', () => {
    assert.deepEqual(colonneInvio(MARCO, 'operatori'),
        { sotto: 'Esterno pagato dal Banco', dettaglio: 'Assistente sociale, Psicologo', giorno: '5 ottobre 2026' });
    assert.deepEqual(colonneInvio(ANNA, 'operatori'), { sotto: 'Interno del Banco', dettaglio: '', giorno: '' },
        'prima dell’invio le figure non ci sono ancora');
    assert.equal(colonneInvio({ ...MARCO, rettificataIl: '2026-10-20T22:30:00Z' }, 'operatori').giorno,
        '21 ottobre 2026', 'conta l’ultimo invio, nel giorno di Roma');
    assert.deepEqual(colonneInvio(OPT_A, 'opt'), { sotto: '', dettaglio: 'OPT-0042', giorno: '' });
});

/**
 * Il quadro del Banco con i soli nodi che il codice cerca; il server risponde per indirizzo. Le risposte di un
 * indirizzo in {@code trattenute} aspettano {@code rilascia()}; quelle in {@code risposte} sostituiscono le solite.
 */
function quadroBanco(t, opzioni = {}) {
    const conDato = (tag, dati = {}, proprieta = {}) => {
        const nodo = Object.assign(new NodoFinto(tag), proprieta);
        Object.assign(nodo.dataset, dati);
        return nodo;
    };
    const tabella = ({ gruppo }) => {
        const nodo = conDato('table', { totali: gruppo });
        nodo.append(new NodoFinto('tbody'));
        return nodo;
    };
    const promemoria = conDato('button', { promemoria: '' });
    promemoria.append(conDato('span', { promemoriaConta: '' }));
    const radice = new NodoFinto('div', { id: 'monitoraggio-banco' });
    const titolo = new NodoFinto('h2', { id: 'monitoraggio-titolo' });
    const anno = new NodoFinto('select', { id: 'monitoraggio-anno' });
    const trimestri = new NodoFinto('div', { classe: 'segmenti mon-trimestri' });
    for (const numero of [1, 2, 3, 4]) trimestri.append(conDato('button', { trimestre: String(numero) }));
    const esito = new NodoFinto('p', { id: 'monitoraggio-esito' });
    const avvisoAnni = new NodoFinto('p', { id: 'monitoraggio-anni-avviso' });
    avvisoAnni.hidden = true;
    avvisoAnni.append(conDato('button', { anniRiprova: '' }));
    const invii = new NodoFinto('div', { id: 'monitoraggio-invii' });
    const segmenti = new NodoFinto('div', { classe: 'segmenti mon-tipi' });
    segmenti.append(conDato('button', { tipo: 'operatori' }), conDato('button', { tipo: 'opt' }));
    const kpi = new NodoFinto('dl', { classe: 'kpi' });
    for (const chiave of ['OPERATORE', 'OPT']) {
        kpi.append(conDato('span', { kpi: chiave }), conDato('i', { avanz: chiave }, { style: {} }));
    }
    kpi.append(conDato('span', { kpi: 'costo' }));
    radice.append(titolo, conDato('p', { monMesi: '' }), anno, trimestri, avvisoAnni, esito, kpi, conDato('a', { scaricaTotali: '' }),
        ...GRUPPI.map(tabella), new NodoFinto('ul', { id: 'monitoraggio-figure' }),
        new NodoFinto('p', { id: 'monitoraggio-figure-nota' }),
        conDato('a', { scaricaTutte: '' }), segmenti, promemoria, invii);
    // Il pannello laterale ha i suoi test: qui basta sapere che cosa gli si chiede di mostrare.
    const pannello = { open: false, aperture: 0, contenuto: null, apri(contenuto) {
        Object.assign(this, { open: true, aperture: this.aperture + 1, contenuto });
    } };
    const sezione = new NodoFinto('section', { id: 'rendicontazione' });
    const campiPromemoria = Object.fromEntries(['datiRichiesti', 'anno', 'trimestre']
        .map(nome => [nome, new NodoFinto('select')]));
    const formPromemoria = Object.assign(new NodoFinto('form', { id: 'comunicazione-promemoria' }),
        { elements: { namedItem: nome => campiPromemoria[nome] ?? null } });
    const perId = new Map([radice, titolo, anno, esito, avvisoAnni, invii, sezione, formPromemoria]
        .map(nodo => [nodo.id, nodo]));
    const documento = {
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        querySelector: () => null,
        body: new NodoFinto('body'),
        activeElement: null,
        ...ascoltatoriDocumento()
    };
    const chiamate = [];
    /** Per ogni chiamata, l'indirizzo e il segnale con cui la lettura si annulla. */
    const segnali = [];
    /** Indirizzi che rispondono 503 con il testo del server, come un servizio momentaneamente giù. */
    const guasti = new Set();
    const trattenute = new Set();
    const inAttesa = [];
    const risposte = new Map();
    sostituisciGlobale(t, 'document', documento);
    sostituisciGlobale(t, 'fetch', async (url, opzioni = {}) => {
        chiamate.push(url);
        segnali.push([url, opzioni.signal]);
        const indirizzo = new URL(url, 'https://picus.test');
        if (trattenute.has(indirizzo.pathname)) await new Promise(continua => inAttesa.push(continua));
        if (risposte.has(indirizzo.pathname)) return Response.json(risposte.get(indirizzo.pathname));
        if (guasti.has(indirizzo.pathname)) {
            return Response.json({ messaggio: 'Servizio non disponibile' }, { status: 503, headers: { 'Retry-After': '60' } });
        }
        if (indirizzo.pathname === '/api/monitoraggio/trimestri') return Response.json(PERIODI);
        if (indirizzo.pathname.startsWith('/api/monitoraggio/trimestri/')) {
            const [annoChiesto, numero] = indirizzo.pathname.split('/').slice(4, 6).map(Number);
            const trimestre = { anno: annoChiesto, numero };
            if (indirizzo.pathname.endsWith('/invii')) {
                const elementi = indirizzo.searchParams.get('tipo') === 'opt' ? [OPT_A] : [MARCO, ANNA];
                return Response.json({ elementi, pagina: 0, dimensione: 20, totale: elementi.length });
            }
            if (annoChiesto === 2025) {
                // Nel 2025 hanno inviato tutti: non c'è nessuno a cui ricordarlo.
                return Response.json({ ...RIEPILOGO, trimestre, operatori: { ...RIEPILOGO.operatori, ricevute: 4 },
                    opt: { ...RIEPILOGO.opt, ricevute: 2 } });
            }
            return Response.json({ ...RIEPILOGO, trimestre });
        }
        if (indirizzo.pathname === `/api/monitoraggio/schede/${SCHEDA}`) {
            return Response.json({ id: SCHEDA, tipo: 'OPERATORE', trimestre: RIEPILOGO.trimestre, anagrafica: null,
                inquadramento: null, ore: null, attivita: { destinatari: { donne: 31, uomini: 27 } } });
        }
        return Response.json({ messaggio: 'Non trovato' }, { status: 404 });
    });
    const iscrizioni = [];
    initMonitoraggioBanco(documento, {
        creaPannello: () => pannello,
        segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; },
        ...opzioni
    });
    return {
        iscrizioni,
        /** Una scheda inviata o rettificata: il server segnala il monitoraggio. */
        segnale: async () => {
            await Promise.all(iscrizioni.map(({ aggiorna }) => aggiorna({ automatica: true, segnale: true })));
            await attendi();
        },
        radice, titolo, anno, esito, avvisoAnni, invii, pannello, chiamate, segnali, guasti, campiPromemoria, trattenute, risposte,
        rilascia: async () => {
            for (const continua of inAttesa.splice(0)) continua();
            await attendi();
        },
        trimestre: numero => trimestri.querySelector(`[data-trimestre="${numero}"]`),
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
    assert.deepEqual(quadro.chiamate, []);

    await quadro.mostra();
    assert.deepEqual(quadro.chiamate.map(url => new URL(url, 'https://picus.test').pathname).sort(),
        ['/api/monitoraggio/trimestri', TRIMESTRE, `${TRIMESTRE}/invii`], 'parte dall’ultimo trimestre concluso');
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

    const tabella = gruppo => testi(quadro.nodo(`[data-totali="${gruppo}"] tbody`));
    assert.deepEqual(tabella('nuclei')[0], ['Incontrati', '24', '10', '34']);
    assert.deepEqual(tabella('destinatari'),
        [['Donne', '31', '5', '36'], ['Uomini', '27', '4', '31'], ['Totale', '58', '9', '67']]);
    assert.equal(quadro.nodo('[data-totali="destinatari"] tbody').children.at(-1).className, 'tot');
    assert.deepEqual(tabella('eta').map(([nome]) => nome),
        ['Meno di 18 anni', 'Da 18 a 29 anni', 'Da 30 a 64 anni', '65 anni e più']);
    assert.deepEqual(tabella('diCui').at(-1), ['Senza dimora', '0', '0', '0']);
    assert.deepEqual(testi(quadro.nodo('#monitoraggio-figure')), [
        ['Assistente sociale2 schede', '250,5 ore4.609,20 €'], ['Psicologo2 schede', '40 ore1.000,00 €']]);
    const nota = quadro.nodo('#monitoraggio-figure-nota');
    assert.equal(nota.hidden, false, 'una scheda con più figure conta in ognuna: la nota lo dice');
    assert.equal(nota.textContent, 'Chi ha lavorato in più figure conta una volta in ognuna: le schede in tutto sono 3.');

    const righe = quadro.invii.querySelectorAll('.mon-invio');
    assert.deepEqual(righe.map(riga => riga.querySelector('.chip').textContent), ['Inviata', 'Da inviare']);
    assert.deepEqual(righe[0].querySelector('.mon-invio-dati').children.map(cella => cella.textContent),
        ['Assistente sociale, Psicologo', '5 ottobre 2026']);
    assert.deepEqual(righe[1].querySelector('.mon-invio-dati').children.map(cella => cella.className),
        ['mon-invio-dettaglio mon-vuoto', 'mon-invio-giorno mon-vuoto'], 'senza scheda figure e giorno restano vuoti');
    assert.equal(righe[0].querySelector('a').href, `/api/monitoraggio/schede/${SCHEDA}/excel`);
    assert.equal(righe[1].querySelector('.riga-apri'), null, 'chi non ha inviato non ha una scheda da aprire');
    assert.deepEqual(quadro.invii.querySelector('.list-columns').children.map(colonna => colonna.textContent),
        ['Operatore', 'Figure professionali', 'Ultimo invio', 'Stato']);
});

test('anno e trimestre: gli anni con schede nel menu, il trimestre in corso spento, il cambio rilegge il quadro', async t => {
    const quadro = quadroBanco(t);
    await quadro.mostra();
    assert.deepEqual(quadro.anno.children.map(voce => voce.value), ['2026', '2025', '2024']);
    assert.equal(quadro.anno.value, '2026');
    assert.deepEqual([1, 2, 3, 4].map(numero => quadro.trimestre(numero).getAttribute('aria-pressed')),
        ['false', 'false', 'true', 'false']);
    assert.deepEqual([1, 2, 3, 4].map(numero => quadro.trimestre(numero).disabled), [false, false, false, true],
        'il 4º trimestre del 2026 non è ancora concluso');

    const chiamate = quadro.chiamate.length;
    await quadro.trimestre(4).dispatch('click');
    await attendi();
    assert.equal(quadro.chiamate.length, chiamate, 'un trimestre spento non legge nulla');

    await quadro.trimestre(1).dispatch('click');
    await attendi();
    assert.equal(quadro.titolo.textContent, '1º trimestre 2026');
    assert.equal(quadro.nodo('[data-scarica-totali]').href, '/api/monitoraggio/trimestri/2026/1/totali.xlsx');
    assert.equal(quadro.trimestre(1).getAttribute('aria-pressed'), 'true');

    quadro.anno.value = '2025';
    await quadro.anno.dispatch('change');
    await attendi();
    assert.equal(quadro.titolo.textContent, '1º trimestre 2025', 'cambiando anno il trimestre resta');
    assert.equal(quadro.trimestre(4).disabled, false, 'del 2025 sono conclusi tutti e quattro');
    await quadro.trimestre(4).dispatch('click');
    await attendi();
    assert.equal(quadro.nodo('[data-scarica-tutte]').href, '/api/monitoraggio/trimestri/2025/4/schede.zip');

    quadro.anno.value = '2026';
    await quadro.anno.dispatch('change');
    await attendi();
    assert.equal(quadro.titolo.textContent, '3º trimestre 2026', 'il 4º del 2026 non c’è: si torna all’ultimo concluso');
    assert.ok(quadro.chiamate.includes('/api/monitoraggio/trimestri/2026/3'));
});

test('le OPT si scelgono dal segmento, e il pannello di una scheda si apre con le sue voci', async t => {
    const quadro = quadroBanco(t);
    await quadro.mostra();

    await quadro.invii.querySelector('.riga-apri').dispatch('click');
    await attendi();
    assert.ok(quadro.pannello.open);
    assert.ok(quadro.chiamate.includes(`/api/monitoraggio/schede/${SCHEDA}`));
    const { titolo, etichetta, corpo: [stato, corpo], piede: [scarica], origine } = quadro.pannello.contenuto;
    assert.equal(titolo, 'Marco Esposito');
    assert.equal(etichetta, 'Scheda operatore · 3º trimestre 2026');
    assert.equal(origine, quadro.invii.querySelector('.riga-apri'), 'alla chiusura il fuoco torna alla riga');
    assert.equal(stato.textContent, 'Inviata il 5 ottobre 2026');
    assert.equal(scarica.href, `/api/monitoraggio/schede/${SCHEDA}/excel`);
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
    assert.equal(righe[0].querySelector('.mon-invio-dati').children[0].textContent, 'OPT-0042');
    assert.equal(righe[0].querySelector('.picus-meta'), null, 'sotto il nome di una OPT non c’è altro');
    assert.deepEqual(quadro.invii.querySelector('.list-columns').children.map(colonna => colonna.textContent),
        ['OPT', 'Codice struttura', 'Ultimo invio', 'Stato']);
});

test('il promemoria conta chi manca, si spegne se non manca nessuno e apre quello del trimestre', async t => {
    const quadro = quadroBanco(t);
    await quadro.mostra();
    const promemoria = quadro.nodo('[data-promemoria]');
    assert.equal(quadro.nodo('[data-promemoria-conta]').textContent, '1');
    assert.equal(promemoria.getAttribute('aria-label'), 'Promemoria a chi manca: 1 operatore');
    assert.equal(promemoria.disabled, false);

    await promemoria.dispatch('click');
    const valori = () => Object.fromEntries(Object.entries(quadro.campiPromemoria)
        .map(([nome, campo]) => [nome, campo.value]));
    assert.deepEqual(valori(), { datiRichiesti: 'SCHEDE', anno: '2026', trimestre: '3' });

    await quadro.nodo('.segmenti [data-tipo="opt"]').dispatch('click');
    await attendi();
    assert.equal(promemoria.getAttribute('aria-label'), 'Promemoria a chi manca: 1 OPT');
    await promemoria.dispatch('click');
    assert.equal(valori().datiRichiesti, 'CONTEGGI');

    quadro.anno.value = '2025';
    await quadro.anno.dispatch('change');
    await attendi();
    assert.equal(quadro.nodo('[data-promemoria-conta]').textContent, '0');
    assert.equal(promemoria.disabled, true, 'nel 2025 hanno inviato tutte le OPT');
    await quadro.nodo('.segmenti [data-tipo="operatori"]').dispatch('click');
    await attendi();
    assert.equal(promemoria.getAttribute('aria-label'), 'Promemoria a chi manca: 0 operatori');
    assert.equal(promemoria.disabled, true);
});

test('cambiando periodo i numeri del precedente spariscono e il promemoria resta spento finché non arriva il nuovo', async t => {
    const quadro = quadroBanco(t);
    await quadro.mostra();
    const promemoria = quadro.nodo('[data-promemoria]');
    assert.equal(promemoria.disabled, false, 'nel 3º trimestre 2026 manca un operatore');

    quadro.guasti.add('/api/monitoraggio/trimestri/2025/3');
    quadro.anno.value = '2025';
    await quadro.anno.dispatch('change');
    assert.equal(promemoria.disabled, true, 'durante la lettura il conteggio del 2026 non vale più');
    await attendi();
    assert.equal(quadro.titolo.textContent, '3º trimestre 2025');
    assert.ok(quadro.esito.classList.contains('picus-errore'));
    assert.equal(promemoria.disabled, true, 'dopo l’errore il promemoria resta spento');
    assert.equal(quadro.nodo('[data-promemoria-conta]').textContent, '');
    assert.equal(promemoria.getAttribute('aria-label'), null);
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '—');
    assert.equal(quadro.nodo('[data-avanz="OPERATORE"]').style.width, '0');
    assert.equal(quadro.nodo('[data-kpi="costo"]').textContent, '—');
    assert.equal(quadro.nodo('.segmenti [data-tipo="opt"]').textContent, 'OPT');
    const nuclei = testi(quadro.nodo('[data-totali="nuclei"] tbody'));
    assert.deepEqual(nuclei[0], ['Incontrati', '—', '—', '—'], 'le voci restano, i numeri del 2026 no');
    assert.deepEqual(testi(quadro.nodo('[data-totali="destinatari"] tbody')).at(-1), ['Totale', '—', '—', '—']);
    assert.deepEqual(testi(quadro.nodo('#monitoraggio-figure')), []);
    assert.equal(quadro.nodo('#monitoraggio-figure-nota').hidden, true, 'senza riepilogo nessuna nota');

    quadro.guasti.clear();
    await quadro.trimestre(4).dispatch('click');
    await attendi();
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '4 di 4');
    assert.equal(quadro.nodo('[data-promemoria-conta]').textContent, '0');
    assert.equal(promemoria.disabled, true, 'nel 2025 hanno inviato tutti');
});

test('senza i periodi del server lo dice un avviso e nessun trimestre si legge; si riprova con «Riprova» o riaprendo', async t => {
    const quadro = quadroBanco(t);
    const letture = () => quadro.chiamate.filter(url => url === '/api/monitoraggio/trimestri').length;
    quadro.guasti.add('/api/monitoraggio/trimestri');
    await quadro.mostra();
    assert.equal(quadro.avvisoAnni.hidden, false);
    assert.deepEqual(quadro.chiamate, ['/api/monitoraggio/trimestri'],
        'senza l’ultimo trimestre concluso del server il browser non ne sceglie uno da sé');
    await quadro.trimestre(1).dispatch('click');
    await quadro.nodo('.segmenti [data-tipo="opt"]').dispatch('click');
    await attendi();
    assert.equal(quadro.chiamate.length, 1, 'trimestri e segmenti non leggono nulla prima dei periodi');

    await quadro.mostra();
    assert.equal(letture(), 2, 'riaprendo la sezione si riprova');
    assert.equal(quadro.avvisoAnni.hidden, false);

    quadro.guasti.clear();
    await quadro.avvisoAnni.querySelector('[data-anni-riprova]').dispatch('click');
    await attendi();
    assert.equal(quadro.avvisoAnni.hidden, true);
    assert.deepEqual(quadro.anno.children.map(voce => voce.value), ['2026', '2025', '2024']);
    assert.equal(quadro.titolo.textContent, '3º trimestre 2026', 'arrivati i periodi si apre l’ultimo concluso');
    assert.ok(quadro.chiamate.includes(TRIMESTRE));

    await quadro.mostra();
    assert.equal(letture(), 3, 'letti i periodi, riaprendo non si rileggono');
});

test('due omonimi si distinguono dall’ID dell’account sotto il nome (#486)', () => {
    const omonimo = { ...ANNA, omonimo: true };
    assert.deepEqual(colonneInvio(omonimo, 'operatori'),
        { sotto: `Interno del Banco · ID account ${ANNA.id}`, dettaglio: '', giorno: '' });
    assert.equal(colonneInvio({ ...OPT_A, omonimo: true }, 'opt').sotto, `ID account ${OPT_A.id}`);
    assert.equal(colonneInvio(ANNA, 'operatori').sotto, 'Interno del Banco', 'senza omonimi l’ID non serve');
});

test('una riga ancora in pagina durante il cambio di trimestre apre la scheda con il suo trimestre (#482)', async t => {
    const quadro = quadroBanco(t);
    await quadro.mostra();
    quadro.trattenute.add('/api/monitoraggio/trimestri/2026/2/invii');

    await quadro.trimestre(2).dispatch('click');
    await attendi();
    assert.equal(quadro.titolo.textContent, '2º trimestre 2026');
    await quadro.invii.querySelector('.riga-apri').dispatch('click');
    await attendi();
    assert.ok(quadro.chiamate.includes(`/api/monitoraggio/schede/${SCHEDA}`));
    assert.equal(quadro.pannello.contenuto.etichetta,
        'Scheda operatore · 3º trimestre 2026', 'la riga è del 3º trimestre: l’intestazione lo dice');

    await quadro.rilascia();
    assert.ok(quadro.chiamate.some(url => url.startsWith('/api/monitoraggio/trimestri/2026/2/invii')));
});

test('cambiando periodo il riepilogo ancora in viaggio si annulla e la sua risposta tardiva non si mostra', async t => {
    const quadro = quadroBanco(t);
    quadro.trattenute.add(TRIMESTRE);
    await quadro.mostra();
    const [, primo] = quadro.segnali.find(([url]) => url === TRIMESTRE);

    quadro.anno.value = '2025';
    await quadro.anno.dispatch('change');
    await attendi();
    assert.equal(primo.aborted, true, 'la lettura del periodo precedente non serve più');
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '4 di 4');

    await quadro.rilascia();
    assert.equal(quadro.titolo.textContent, '3º trimestre 2025');
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '4 di 4', 'il 2026 arrivato dopo non prende il posto');
    assert.equal(quadro.esito.textContent, '');
});

test('una scheda aperta dopo un’altra annulla la lettura della prima e ne mostra solo le voci', async t => {
    const quadro = quadroBanco(t);
    await quadro.mostra();
    quadro.trattenute.add(`/api/monitoraggio/schede/${SCHEDA}`);
    const righe = quadro.invii.querySelectorAll('.riga-apri');
    // Il click attende la lettura trattenuta: qui non si aspetta, si lascia solo partire.
    void righe[0].dispatch('click');
    await attendi();
    void righe[0].dispatch('click');
    await attendi();
    const letture = quadro.segnali.filter(([url]) => url === `/api/monitoraggio/schede/${SCHEDA}`);
    assert.equal(letture.length, 2);
    assert.equal(letture[0][1].aborted, true);
    assert.equal(letture[1][1].aborted, false);
    await quadro.rilascia();
    assert.equal(quadro.pannello.aperture, 2);
    assert.ok(!JSON.stringify(quadro.pannello.contenuto.corpo.at(-1).textContent).includes('Caricamento'),
        'la seconda apertura mostra le voci arrivate');
});

test('tornando nella sezione il quadro si rilegge sul periodo mostrato, senza svuotarsi (#483)', async t => {
    const quadro = quadroBanco(t);
    await quadro.mostra();
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '3 di 4');
    assert.equal(quadro.nodo('[data-promemoria]').disabled, false);
    const inviiLetti = () => quadro.chiamate.filter(url => url.startsWith(`${TRIMESTRE}/invii`)).length;
    assert.equal(inviiLetti(), 1);

    // Nel frattempo un'altra sessione invia la quarta scheda.
    quadro.risposte.set(TRIMESTRE, { ...RIEPILOGO, operatori: { ...RIEPILOGO.operatori, ricevute: 4 } });
    quadro.trattenute.add(TRIMESTRE);
    await quadro.mostra();
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '3 di 4',
        'durante la rilettura i numeri restano, senza trattini');
    await quadro.rilascia();
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '4 di 4');
    assert.equal(quadro.nodo('[data-promemoria-conta]').textContent, '0');
    assert.equal(quadro.nodo('[data-promemoria]').disabled, true, 'non manca più nessuno');
    assert.equal(inviiLetti(), 2, 'anche l’elenco degli invii si rilegge');
    assert.equal(quadro.titolo.textContent, '3º trimestre 2026');
});

test('una scheda inviata mentre il quadro è aperto aggiorna numeri e invii da sola', async t => {
    const quadro = quadroBanco(t);
    assert.deepEqual(quadro.iscrizioni.map(({ argomento }) => argomento), ['monitoraggio']);
    await quadro.segnale();
    assert.deepEqual(quadro.chiamate, [], 'prima della prima apertura una novità non legge nulla');

    await quadro.mostra();
    const inviiLetti = () => quadro.chiamate.filter(url => url.startsWith(`${TRIMESTRE}/invii`)).length;
    quadro.risposte.set(TRIMESTRE, { ...RIEPILOGO, operatori: { ...RIEPILOGO.operatori, ricevute: 4 } });
    await quadro.segnale();

    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '4 di 4');
    assert.equal(inviiLetti(), 2, 'anche l’elenco degli invii si rilegge');
    assert.equal(quadro.esito.textContent, '');
});

/** Apre il quadro con l'indirizzo dato, senza periodo nelle opzioni; restituisce gli indirizzi sostituiti. */
function conIndirizzo(t, indirizzo) {
    const url = new URL(indirizzo, 'https://picus.test');
    const sostituiti = [];
    sostituisciGlobali(t, {
        location: { pathname: url.pathname, search: url.search, hash: url.hash },
        history: { state: { voce: 1 }, replaceState: (stato, titolo, nuovo) => sostituiti.push([stato, nuovo]) }
    });
    return { quadro: quadroBanco(t), sostituiti };
}

const CASI_INDIRIZZO = [
    { caso: 'l’indirizzo di un’altra vista resta com’è: il monitoraggio non tocca vista e frammento',
        indirizzo: '/banco/dashboard?vista=archivio#richieste', sostituiti: [], titolo: '3º trimestre 2026' },
    { caso: 'dall’indirizzo si tolgono solo anno e trimestre, gli altri parametri e il frammento restano',
        indirizzo: '/banco/dashboard?vista=archivio&anno=2025&trimestre=2&ordine=recenti#rendicontazione',
        sostituiti: [[{ voce: 1 }, '/banco/dashboard?vista=archivio&ordine=recenti#rendicontazione']],
        titolo: '2º trimestre 2025' },
    { caso: 'anno e trimestre di un periodo non concluso si tolgono e il quadro apre l’ultimo concluso',
        indirizzo: '/banco/dashboard?anno=2026&trimestre=4#rendicontazione',
        sostituiti: [[{ voce: 1 }, '/banco/dashboard#rendicontazione']], titolo: '3º trimestre 2026' }
];

for (const { caso, indirizzo, sostituiti: attesi, titolo } of CASI_INDIRIZZO) {
    test(caso, async t => {
        const { quadro, sostituiti } = conIndirizzo(t, indirizzo);
        await quadro.mostra();
        assert.deepEqual(sostituiti, attesi, 'indirizzo sostituito nella cronologia');
        assert.equal(quadro.titolo.textContent, titolo);
    });
}

test('la notifica di completamento apre il quadro sul suo trimestre (#485)', async t => {
    const notifica = { tipo: 'SCHEDE_TRIMESTRE_COMPLETE', anno: 2025, trimestre: 2 };
    const indirizzo = indirizzoNotifica(notifica, 'banco');
    assert.equal(indirizzo, '/banco/dashboard?anno=2025&trimestre=2#rendicontazione');
    const ricerca = new URL(indirizzo, 'https://picus.test').search;
    assert.deepEqual(periodoDaIndirizzo(ricerca), { anno: 2025, numero: 2 });
    assert.equal(periodoDaIndirizzo(''), null);
    const ammesso = indirizzo => periodoAmmesso(periodoDaIndirizzo(indirizzo), ULTIMO, PRIMO);
    assert.deepEqual(ammesso(ricerca), { anno: 2025, numero: 2 });
    assert.equal(ammesso('?anno=2026&trimestre=4'), null, 'un trimestre non concluso non si apre');
    assert.equal(ammesso('?anno=1999&trimestre=4'), null, 'nemmeno uno prima del primo ammesso');
    assert.equal(ammesso('?anno=2025&trimestre=5'), null);

    const quadro = quadroBanco(t, { periodo: periodoDaIndirizzo(ricerca) });
    await quadro.mostra();
    assert.equal(quadro.titolo.textContent, '2º trimestre 2025');
    assert.ok(quadro.chiamate.includes('/api/monitoraggio/trimestri/2025/2'));
    assert.ok(!quadro.chiamate.includes(TRIMESTRE), 'l’ultimo trimestre concluso non si legge');
    assert.equal(quadro.anno.value, '2025');
    assert.equal(quadro.trimestre(2).getAttribute('aria-pressed'), 'true');
});

test('solo il conteggio degli operatori in attesa di verifica non è definitivo; senza il campo lo è', () => {
    assert.equal(conteggioInVerifica({ ...RIEPILOGO, verificaCompletezza: 'IN_ATTESA' }, 'operatori'), true);
    assert.equal(conteggioInVerifica({ ...RIEPILOGO, verificaCompletezza: 'IN_ATTESA' }, 'opt'), false);
    assert.equal(conteggioInVerifica({ ...RIEPILOGO, verificaCompletezza: 'VERIFICATA' }, 'operatori'), false);
    assert.equal(conteggioInVerifica(RIEPILOGO, 'operatori'), false, 'il percorso locale non manda il campo');
    assert.equal(conteggioInVerifica(null, 'operatori'), false);
});

test('con la completezza degli operatori in attesa di verifica il numero lo dice, così non si legge come definitivo', async t => {
    const quadro = quadroBanco(t);
    quadro.risposte.set(TRIMESTRE, { ...RIEPILOGO, verificaCompletezza: 'IN_ATTESA' });
    await quadro.mostra();
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '3 di 4 · In attesa di verifica');
    assert.equal(quadro.nodo('[data-avanz="OPERATORE"]').style.width, '75%');
    assert.equal(quadro.nodo('[data-kpi="OPT"]').textContent, '1 di 2', 'i conteggi delle OPT non si verificano');

    quadro.risposte.set(TRIMESTRE, { ...RIEPILOGO, verificaCompletezza: 'VERIFICATA' });
    await quadro.segnale();
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '3 di 4', 'verificato, il conteggio è definitivo');
});

test('con il monitoraggio non disponibile (503) riepilogo, invii e scheda mostrano il testo del server', async t => {
    const quadro = quadroBanco(t);
    quadro.guasti.add(TRIMESTRE);
    quadro.guasti.add(`${TRIMESTRE}/invii`);
    await quadro.mostra();
    assert.equal(quadro.esito.textContent, 'Servizio non disponibile');
    assert.ok(quadro.esito.classList.contains('picus-errore'));
    assert.equal(quadro.nodo('[data-kpi="OPERATORE"]').textContent, '—');
    assert.equal(quadro.invii.querySelector('.picus-errore')?.textContent, 'Servizio non disponibile');

    quadro.guasti.clear();
    quadro.guasti.add(`/api/monitoraggio/schede/${SCHEDA}`);
    await quadro.mostra();
    assert.equal(quadro.esito.textContent, '', 'tornato il servizio, il quadro si rilegge');
    await quadro.invii.querySelector('.riga-apri').dispatch('click');
    await attendi();
    const voci = quadro.pannello.contenuto.corpo.at(-1);
    assert.equal(voci.querySelector('.picus-errore')?.textContent, 'Servizio non disponibile');
    assert.equal(quadro.chiamate.some(url => /totali\.xlsx|schede\.zip|\/excel$/.test(url)), false,
        'i download sono collegamenti del browser, non letture della pagina');
});
