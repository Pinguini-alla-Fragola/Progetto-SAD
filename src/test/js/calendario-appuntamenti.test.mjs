/*
 * Calendario degli appuntamenti di OPT e operatori: griglia del mese dal lunedì, giorni e orari di Roma, schede che
 * aprono la richiesta, filtro della OPT, settimana sul telefono con il mese apribile, tastiera e letture fuori ordine.
 * Il DOM è quello minimo condiviso dai test dell'interfaccia.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, sostituisciGlobale } from './supporto/ambiente.mjs';
import {
    CalendarioAppuntamenti, PERCORSO, ancoraDaVenire, conGiornoEOra, filtrati, giornoBreve, nomeGiorno, nomeMese, oggiARoma,
    periodoDelMese, schedaAppuntamento, settimaneDelMese, spostaGiorni, spostaMesi, statoVisibile
} from '../../main/resources/static/js/calendario-appuntamenti.js';

function installaDocumento(t) {
    return sostituisciGlobale(t, 'document', {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) })
    });
}

/** Elemento con attributi e figli; gli attributi data-* finiscono anche in dataset, come nel browser. */
const nodo = (tag, attributi = {}, ...figli) => {
    const n = new NodoFinto(tag);
    for (const [nome, valore] of Object.entries(attributi)) {
        n.setAttribute(nome, valore);
        if (nome.startsWith('data-')) n.dataset[nome.slice(5).replace(/-([a-z])/g, (_, c) => c.toUpperCase())] = valore;
    }
    n.append(...figli);
    return n;
};

/** Scheletro come in fragments/calendario.html, con le pillole della OPT. */
function scheletro() {
    const pillola = filtro => nodo('button', { 'data-filtro': filtro, 'aria-pressed': 'false' }, nodo('span'), nodo('b'));
    const espandi = nodo('button', { 'data-calendario-espandi': '', 'aria-expanded': 'false' }, nodo('span'));
    return nodo('div', { 'data-calendario': '' },
        nodo('h2', { 'data-calendario-mese': '' }),
        nodo('button', { 'data-calendario-oggi': '' }),
        nodo('button', { 'data-calendario-sposta': '-1' }),
        nodo('button', { 'data-calendario-sposta': '1' }),
        pillola('tutti'), pillola('erogare'), pillola('richieste'),
        nodo('p', { 'data-calendario-esito': '' }),
        nodo('table', { 'data-calendario-giorni': '' }, nodo('tbody')),
        espandi,
        nodo('h3', { 'data-calendario-titolo-giorno': '' }),
        nodo('div', { 'data-calendario-giorno': '' }),
        nodo('div', { 'data-calendario-prossimi': '' }));
}

const riga = (n, campi = {}) => ({
    richiestaId: 'r' + n, ruolo: 'EROGATORE', stato: 'CONFERMATO', dataOra: '2026-12-09T09:30:00Z',
    modalita: 'IN_PRESENZA', misura: 'Misura ' + n, tipoDestinatario: 'PERSONA', comune: 'Portici',
    luogo: 'Via Libertà 31, Portici', erogatore: null, referente: null, ...campi
});

const clic = bottone => bottone.dispatchEvent({ type: 'click' });

function calendario(t, { righe = [], telefono = false, leggi } = {}) {
    installaDocumento(t);
    const radice = scheletro();
    const letture = [];
    const schermo = { matches: telefono };
    const vista = new CalendarioAppuntamenti(radice, {
        oggi: () => '2026-12-09',
        telefono: schermo,
        leggi: leggi ?? (async (url, opzioni) => { letture.push({ url, opzioni }); return structuredClone(righe); })
    });
    const parte = nome => radice.querySelector('[data-calendario-' + nome + ']');
    const giorno = g => radice.querySelector('[data-giorno="' + g + '"]');
    return { radice, vista, letture, parte, giorno, schermo };
}

test('la griglia parte dal lunedì e copre il mese con i giorni dei mesi vicini', () => {
    const dicembre = settimaneDelMese('2026-12-17');
    assert.equal(dicembre.length, 5);
    assert.deepEqual([dicembre[0][0], dicembre.at(-1)[6]], ['2026-11-30', '2027-01-03']);
    const agosto = settimaneDelMese('2026-08-01');
    assert.equal(agosto.length, 6, 'il primo è sabato e il 31 è lunedì');
    assert.deepEqual([agosto[0][0], agosto.at(-1)[0]], ['2026-07-27', '2026-08-31']);
    const febbraio = settimaneDelMese('2027-02-10');
    assert.equal(febbraio.length, 4, 'dal lunedì 1 alla domenica 28');
});

test('giorni e mesi si spostano sul calendario, senza fusi orari', () => {
    assert.equal(spostaGiorni('2026-12-28', 7), '2027-01-04');
    assert.equal(spostaGiorni('2027-03-28', 1), '2027-03-29');
    assert.equal(spostaMesi('2027-01-31', 1), '2027-02-28');
    assert.equal(spostaMesi('2028-03-31', -1), '2028-02-29');
    assert.equal(spostaMesi('2026-12-09', 1), '2027-01-09');
});

test('si legge la griglia e cinque settimane dopo, entro i 92 giorni del server', () => {
    const GIORNO_MS = 86_400_000;
    const MASSIMO_GIORNI_SERVER = 92;
    assert.deepEqual(periodoDelMese('2026-12-09'), { dal: '2026-11-30', al: '2027-02-07' });
    const { dal, al } = periodoDelMese('2026-08-15');
    assert.deepEqual([dal, al], ['2026-07-27', '2026-10-11'], 'sei settimane di griglia');
    assert.ok((Date.parse(al) - Date.parse(dal)) / GIORNO_MS + 1 <= MASSIMO_GIORNI_SERVER);
});

test('nomi del mese e dei giorni in italiano', () => {
    assert.equal(nomeMese('2026-12-09'), 'Dicembre 2026');
    assert.equal(nomeGiorno('2026-12-09'), 'mercoledì 9 dicembre');
    assert.equal(giornoBreve('2026-12-16'), 'mer 16');
});

test('giorno e ora sono quelli di Roma, anche a cavallo della mezzanotte e del cambio dell’ora', () => {
    const dopoMezzanotte = conGiornoEOra(riga(1, { dataOra: '2026-12-09T23:30:00Z' }));
    assert.deepEqual([dopoMezzanotte.giorno, dopoMezzanotte.ora], ['2026-12-10', '00:30']);
    const estate = conGiornoEOra(riga(1, { dataOra: '2030-03-31T21:30:00Z' }));
    assert.deepEqual([estate.giorno, estate.ora], ['2030-03-31', '23:30']);
    assert.equal(oggiARoma(new Date('2026-12-31T23:30:00Z')), '2027-01-01');
});

test('lo stato visibile dice chi deve rispondere, il filtro separa da erogare e richieste inviate', () => {
    assert.deepEqual(statoVisibile({ stato: 'CONFERMATO' }), { chiave: 'confermato', testo: 'Confermato dal Banco' });
    assert.equal(statoVisibile({ stato: 'PROPOSTA_DEL_BANCO' }).testo, 'Proposta del Banco: rispondi');
    assert.equal(statoVisibile({ stato: 'IN_ATTESA_DEL_BANCO' }).chiave, 'in-attesa');
    const tutti = [riga(1), riga(2, { ruolo: 'RICHIEDENTE' })];
    assert.deepEqual(filtrati(tutti, 'erogare').map(a => a.richiestaId), ['r1']);
    assert.deepEqual(filtrati(tutti, 'richieste').map(a => a.richiestaId), ['r2']);
    assert.equal(filtrati(tutti, 'altro').length, 2);
});

test('la scheda di chi eroga apre la richiesta e dice luogo, destinatario e stato', t => {
    installaDocumento(t);
    const voce = schedaAppuntamento(conGiornoEOra(riga(7, {
        tipoDestinatario: 'NUCLEO', stato: 'PROPOSTA_DEL_BANCO', dataOra: '2026-12-14T08:00:00Z'
    })), true);
    const link = voce.querySelector('a');
    assert.equal(link.href, '/richieste/r7?da=calendario');
    assert.equal(link.dataset.tipo, 'erogare');
    assert.equal(link.dataset.provvisorio, '');
    assert.equal(link.querySelector('.appuntamento-quando').textContent, '09:00lun 14');
    assert.equal(link.querySelector('.appuntamento-tua'), null);
    const righe = link.querySelectorAll('.appuntamento-riga').map(r => r.textContent);
    assert.deepEqual(righe, ['Via Libertà 31, Portici', 'Nucleo · Portici']);
    const stato = link.querySelector('.status-label');
    assert.equal(stato.textContent, 'Proposta del Banco: rispondi');
    assert.equal(stato.dataset.statoAppuntamento, 'tocca-a-te');
});

test('la scheda della richiesta inviata dice chi eroga e il referente; a distanza niente luogo', t => {
    installaDocumento(t);
    const inviata = schedaAppuntamento(conGiornoEOra(riga(3, {
        ruolo: 'RICHIEDENTE', erogatore: { nome: 'Anna Esposito', ruolo: 'OPERATORE' },
        referente: { nome: 'Maria', cognome: 'Russo', telefono: '081 555 0192' }
    }))).querySelector('a');
    assert.equal(inviata.dataset.tipo, 'richieste');
    assert.equal(inviata.dataset.provvisorio, undefined);
    assert.equal(inviata.querySelector('.appuntamento-tua').textContent, 'Richiesta inviata da te');
    assert.deepEqual(inviata.querySelectorAll('.appuntamento-riga').map(r => r.textContent), [
        'Via Libertà 31, Portici', 'Con Anna Esposito · Operatore del Banco', 'Referente Maria Russo · 081 555 0192'
    ]);

    const distanza = schedaAppuntamento(conGiornoEOra(riga(4, {
        ruolo: 'RICHIEDENTE', modalita: 'A_DISTANZA', luogo: null, erogatore: { nome: 'OPT B', ruolo: 'OPT' }
    }))).querySelector('a');
    assert.deepEqual(distanza.querySelectorAll('.appuntamento-riga').map(r => r.textContent),
        ['A distanza', 'Con OPT B · Organizzazione partner']);
});

test('il mese mostra gli appuntamenti nei giorni, oggi scelto, e l’agenda del giorno con i prossimi', async t => {
    const { vista, letture, parte, giorno } = calendario(t, { righe: [
        riga(1, { dataOra: '2026-12-09T09:30:00Z' }), riga(2, { dataOra: '2026-12-09T15:00:00Z' }),
        riga(3, { dataOra: '2026-12-09T16:00:00Z', stato: 'IN_ATTESA_DEL_BANCO' }),
        riga(4, { dataOra: '2026-12-11T10:00:00Z', ruolo: 'RICHIEDENTE' }), riga(5, { dataOra: '2026-11-30T10:00:00Z' })
    ] });
    await vista.aggiorna();

    assert.deepEqual(letture.map(l => l.url), [PERCORSO + '?dal=2026-11-30&al=2027-02-07']);
    assert.equal(letture[0].opzioni.condividi, false);
    assert.equal(parte('mese').textContent, 'Dicembre 2026');
    const oggi = giorno('2026-12-09');
    assert.equal(oggi.getAttribute('aria-pressed'), 'true');
    assert.equal(oggi.getAttribute('aria-current'), 'date');
    assert.equal(oggi.tabIndex, 0);
    assert.equal(oggi.getAttribute('aria-label'), 'mercoledì 9 dicembre, 3 appuntamenti');
    assert.equal(oggi.querySelectorAll('.evento').length, 2, 'due nella casella');
    assert.equal(oggi.querySelector('.evento-altri').textContent, '+1');
    assert.equal(giorno('2026-12-11').querySelector('.evento').dataset.tipo, 'richieste');
    assert.equal(giorno('2026-12-10').tabIndex, -1);
    assert.ok(giorno('2026-11-30').classList.contains('fuori-mese'));
    assert.ok(giorno('2026-12-08').classList.contains('passato'));

    assert.equal(parte('titolo-giorno').textContent, 'Mercoledì 9 dicembre Oggi');
    assert.equal(parte('giorno').querySelectorAll('.appuntamento').length, 3);
    assert.deepEqual(parte('prossimi').querySelectorAll('.appuntamento').map(a => a.href), ['/richieste/r4?da=calendario']);
});

test('i conteggi tengono gli appuntamenti del mese da oggi in poi, non quelli passati né degli altri mesi', () => {
    const appuntamenti = ['2026-11-30', '2026-12-08', '2026-12-09', '2026-12-31', '2027-01-01']
        .map(giorno => ({ giorno }));
    assert.deepEqual(ancoraDaVenire(appuntamenti, '2026-12', '2026-12-09').map(a => a.giorno),
        ['2026-12-09', '2026-12-31']);
    assert.deepEqual(ancoraDaVenire(appuntamenti, '2026-11', '2026-12-09'), [], 'un mese passato non ha niente da fare');
});

test('un giorno vuoto lo dice; le pillole della OPT contano il mese da oggi in poi e filtrano', async t => {
    const { vista, radice, parte, giorno } = calendario(t, { righe: [
        riga(0, { dataOra: '2026-12-02T16:14:00Z' }),
        riga(1), riga(2, { ruolo: 'RICHIEDENTE', dataOra: '2026-12-15T10:00:00Z' }),
        riga(3, { ruolo: 'RICHIEDENTE', dataOra: '2027-01-05T10:00:00Z' })
    ] });
    await vista.aggiorna();
    const conteggio = filtro => radice.querySelector('[data-filtro="' + filtro + '"] b').textContent;
    assert.deepEqual(['tutti', 'erogare', 'richieste'].map(conteggio), ['2', '1', '1'], 'dicembre, da oggi in poi');
    assert.equal(giorno('2026-12-02').querySelectorAll('.evento').length, 1, 'il passato resta nella griglia');

    clic(radice.querySelector('[data-filtro="erogare"]'));
    assert.equal(radice.querySelector('[data-filtro="erogare"]').getAttribute('aria-pressed'), 'true');
    assert.equal(radice.querySelector('[data-filtro="tutti"]').getAttribute('aria-pressed'), 'false');
    assert.equal(giorno('2026-12-15').querySelectorAll('.evento').length, 0);
    assert.equal(parte('prossimi').querySelector('.agenda-vuota').textContent,
        'Nessun altro appuntamento nelle prossime settimane.');

    clic(radice.querySelector('[data-filtro="tutti"]'));
    clic(giorno('2026-12-10'));
    await attendiGiri();
    assert.equal(vista.scelto, '2026-12-10');
    assert.equal(parte('giorno').querySelector('.agenda-vuota').textContent, 'Nessun appuntamento in questo giorno.');
});

test('le frecce cambiano mese e scelgono il primo giorno, oppure oggi; «Oggi» torna a oggi', async t => {
    const { vista, letture, radice, parte } = calendario(t);
    await vista.aggiorna();
    assert.equal(radice.querySelector('[data-calendario-sposta="1"]').getAttribute('aria-label'), 'Mese successivo');
    clic(radice.querySelector('[data-calendario-sposta="1"]'));
    await attendiGiri();
    assert.equal(vista.scelto, '2027-01-01');
    assert.equal(parte('mese').textContent, 'Gennaio 2027');
    assert.equal(letture.at(-1).url, PERCORSO + '?dal=2026-12-28&al=2027-03-07');

    clic(parte('oggi'));
    await attendiGiri();
    assert.equal(vista.scelto, '2026-12-09');
    assert.equal(letture.length, 3, 'tornando a dicembre si rilegge il suo periodo');
    clic(radice.querySelector('[data-calendario-sposta="-1"]'));
    await attendiGiri();
    assert.equal(vista.scelto, '2026-11-01');
});

test('sul telefono si vede la settimana del giorno scelto e le frecce vanno di sette giorni', async t => {
    const { vista, radice, parte, schermo } = calendario(t, { telefono: true });
    await vista.aggiorna();
    const settimanaScelta = () => radice.querySelector('.settimana-scelta').querySelectorAll('button')
        .map(b => b.dataset.giorno);
    assert.equal(radice.dataset.vista, 'settimana');
    assert.equal(settimanaScelta()[0], '2026-12-07');
    assert.equal(radice.querySelector('[data-calendario-sposta="1"]').getAttribute('aria-label'), 'Settimana successiva');

    for (let i = 0; i < 4; i++) clic(radice.querySelector('[data-calendario-sposta="1"]'));
    await attendiGiri();
    assert.equal(vista.scelto, '2027-01-06');
    assert.equal(parte('mese').textContent, 'Gennaio 2027');
    assert.equal(settimanaScelta()[0], '2027-01-04');

    clic(parte('espandi'));
    assert.equal(radice.dataset.vista, 'mese');
    assert.equal(parte('espandi').getAttribute('aria-expanded'), 'true');
    assert.equal(parte('espandi').querySelector('span').textContent, 'Mostra solo la settimana');
    assert.equal(radice.querySelector('[data-calendario-sposta="-1"]').getAttribute('aria-label'), 'Mese precedente');
    clic(radice.querySelector('[data-calendario-sposta="-1"]'));
    await attendiGiri();
    assert.equal(vista.scelto, '2026-12-09', 'nel mese di oggi si torna a oggi');

    clic(parte('espandi'));
    schermo.matches = false;
    vista.disegna();
    assert.equal(radice.querySelector('[data-calendario-sposta="1"]').getAttribute('aria-label'), 'Mese successivo',
        'sullo schermo largo il mese è sempre intero');
});

test('con la tastiera le frecce spostano il giorno e il fuoco, Pagina su cambia mese', async t => {
    const { vista, parte, giorno } = calendario(t);
    await vista.aggiorna();
    const tasto = async (key, da) => {
        await parte('giorni').dispatch('keydown', { key, target: giorno(da) });
        await attendiGiri();
    };
    await tasto('ArrowRight', '2026-12-09');
    assert.equal(vista.scelto, '2026-12-10');
    assert.equal(globalThis.document.activeElement?.dataset.giorno, '2026-12-10');
    await tasto('ArrowDown', '2026-12-10');
    assert.equal(vista.scelto, '2026-12-17');
    await tasto('Home', '2026-12-17');
    assert.equal(vista.scelto, '2026-12-14');
    await tasto('End', '2026-12-14');
    assert.equal(vista.scelto, '2026-12-20');
    await tasto('PageUp', '2026-12-20');
    assert.equal(vista.scelto, '2026-11-20');
    assert.equal(parte('mese').textContent, 'Novembre 2026');
    await tasto('a', '2026-11-20');
    assert.equal(vista.scelto, '2026-11-20');
});

test('una lettura superata non sovrascrive la più recente; un errore lo dice senza perdere la griglia', async t => {
    const risposte = [];
    const { vista, parte, giorno } = calendario(t, {
        leggi: () => new Promise((risolvi, rifiuta) => risposte.push({ risolvi, rifiuta }))
    });
    const prima = vista.aggiorna();
    const seconda = vista.aggiorna({ automatica: true });
    risposte[1].risolvi([riga(2, { dataOra: '2026-12-09T15:00:00Z' })]);
    await seconda;
    risposte[0].risolvi([riga(1), riga(9)]);
    await prima;
    assert.equal(giorno('2026-12-09').querySelectorAll('.evento').length, 1);
    assert.equal(parte('giorni').hasAttribute('aria-busy'), false);

    const avvisi = t.mock.method(console, 'warn', () => {});
    const terza = vista.aggiorna();
    risposte[2].rifiuta(Object.assign(new Error('rete'), { stato: 502 }));
    await terza;
    assert.equal(parte('esito').textContent, 'Non riusciamo a leggere gli appuntamenti. Riprova tra poco.');
    assert.equal(giorno('2026-12-09').querySelectorAll('.evento').length, 1);
    assert.equal(avvisi.mock.callCount(), 1);

    const quarta = vista.aggiorna();
    risposte[3].rifiuta(Object.assign(new Error('sessione'), { stato: 401, message: 'La sessione è terminata.' }));
    await quarta;
    assert.equal(parte('esito').textContent, 'La sessione è terminata.');
    const quinta = vista.aggiorna();
    risposte[4].risolvi([]);
    await quinta;
    assert.equal(parte('esito').textContent, '');
});

test('finché il mese nuovo non è letto, giorni e agenda non dicono «nessun appuntamento»', async t => {
    const risposte = [];
    const { vista, radice, parte, giorno } = calendario(t, {
        leggi: () => new Promise((risolvi, rifiuta) => risposte.push({ risolvi, rifiuta }))
    });
    t.mock.method(console, 'warn', () => {});
    vista.disegna();
    const prima = vista.aggiorna();
    assert.equal(parte('giorno').textContent, 'Lettura degli appuntamenti…');
    risposte[0].risolvi([riga(1, { dataOra: '2026-12-31T09:00:00Z' })]);
    await prima;
    assert.equal(giorno('2026-12-31').querySelectorAll('.evento').length, 1);

    clic(radice.querySelector('[data-calendario-sposta="1"]'));
    assert.equal(parte('giorni').getAttribute('aria-busy'), 'true');
    assert.equal(giorno('2026-12-31').querySelectorAll('.evento').length, 0, 'il periodo di dicembre non vale per gennaio');
    assert.equal(parte('prossimi').textContent, 'Lettura degli appuntamenti…');
    risposte[1].rifiuta(new Error('rete'));
    await attendiGiri();
    assert.equal(parte('giorno').textContent, 'Appuntamenti non disponibili.');
    assert.equal(parte('esito').textContent, 'Non riusciamo a leggere gli appuntamenti. Riprova tra poco.');

    clic(parte('oggi'));
    assert.equal(giorno('2026-12-31').querySelectorAll('.evento').length, 1, 'dicembre è ancora quello letto');
    assert.equal(risposte.length, 2, 'e non si rilegge');
});

test('tornando a un mese già letto, la lettura in corso di un altro mese non lo sostituisce', async t => {
    const risposte = [];
    const { vista, radice, parte, giorno } = calendario(t, {
        leggi: () => new Promise(risolvi => risposte.push(risolvi))
    });
    const prima = vista.aggiorna();
    risposte[0]([riga(1)]);
    await prima;

    clic(radice.querySelector('[data-calendario-sposta="1"]'));
    assert.equal(parte('giorni').getAttribute('aria-busy'), 'true');
    clic(parte('oggi'));
    assert.equal(parte('giorni').hasAttribute('aria-busy'), false, 'gennaio non si sta più leggendo');
    assert.equal(giorno('2026-12-09').querySelectorAll('.evento').length, 1);

    risposte[1]([riga(2, { dataOra: '2027-01-04T09:00:00Z' })]);
    await attendiGiri();
    assert.equal(vista.scelto, '2026-12-09');
    assert.equal(giorno('2026-12-09').querySelectorAll('.evento').length, 1, 'dicembre resta quello letto');
    assert.match(parte('giorno').textContent, /Misura 1/);
    assert.equal(risposte.length, 2, 'dicembre non si rilegge');
});

test('scegliere un giorno dello stesso mese non scarta l’aggiornamento in corso', async t => {
    const risposte = [];
    const { vista, giorno } = calendario(t, { leggi: () => new Promise(risolvi => risposte.push(risolvi)) });
    const prima = vista.aggiorna();
    risposte[0]([]);
    await prima;

    const aggiornamento = vista.aggiorna({ automatica: true });
    clic(giorno('2026-12-15'));
    risposte[1]([riga(3, { dataOra: '2026-12-15T10:00:00Z' })]);
    await aggiornamento;
    assert.equal(giorno('2026-12-15').querySelectorAll('.evento').length, 1);
});

test('dopo la lettura del mese nuovo il fuoco resta sul giorno scelto con la tastiera, non altrove', async t => {
    const risposte = [];
    const { vista, parte, giorno } = calendario(t, { leggi: () => new Promise(risolvi => risposte.push(risolvi)) });
    const prima = vista.aggiorna();
    risposte[0]([]);
    await prima;

    await parte('giorni').dispatch('keydown', { key: 'PageDown', target: giorno('2026-12-09') });
    assert.equal(vista.scelto, '2027-01-09');
    risposte[1]([riga(4, { dataOra: '2027-01-09T09:00:00Z' })]);
    await attendiGiri();
    const attivo = globalThis.document.activeElement;
    assert.equal(attivo?.dataset.giorno, '2027-01-09');
    assert.ok(parte('giorni').contains(attivo), 'il fuoco è ancora nella griglia ridisegnata');
    assert.equal(attivo.querySelectorAll('.evento').length, 1);

    parte('oggi').focus();
    const aggiornamento = vista.aggiorna({ automatica: true });
    risposte[2]([]);
    await aggiornamento;
    assert.equal(globalThis.document.activeElement, parte('oggi'), 'chi ha spostato il fuoco lo ritrova dove l’ha messo');
});

test('l’avviso di una lettura fallita vale solo per il suo mese; quello di sessione scaduta resta', async t => {
    const risposte = [];
    const { vista, radice, parte } = calendario(t, {
        leggi: () => new Promise((risolvi, rifiuta) => risposte.push({ risolvi, rifiuta }))
    });
    t.mock.method(console, 'warn', () => {});
    const prima = vista.aggiorna();
    risposte[0].risolvi([riga(1)]);
    await prima;

    const avanti = radice.querySelector('[data-calendario-sposta="1"]');
    clic(avanti);
    risposte[1].rifiuta(new Error('rete'));
    await attendiGiri();
    assert.equal(parte('esito').textContent, 'Non riusciamo a leggere gli appuntamenti. Riprova tra poco.');
    clic(parte('oggi'));
    assert.equal(parte('esito').textContent, '', 'dicembre è letto: l’avviso era di gennaio');

    clic(avanti);
    risposte[2].rifiuta(Object.assign(new Error('sessione'), { stato: 401, message: 'La sessione è terminata.' }));
    await attendiGiri();
    clic(parte('oggi'));
    assert.equal(parte('esito').textContent, 'La sessione è terminata.');
});
