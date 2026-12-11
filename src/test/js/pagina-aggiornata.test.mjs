/*
 * Pagine scritte dal server che seguono la loro risorsa (#441): si ricaricano da sole solo se non tolgono nulla a chi
 * le usa, altrimenti chiedono «Ricarica» nella testata; dopo la ricarica il fuoco torna dov'era. Un riallineamento
 * rilegge la pagina in background e la ricarica solo se l'impronta dei dati è cambiata. Senza il flusso la pagina non
 * si ricarica mai da sola.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { prossimoGiro, sostituisciGlobale } from './supporto/ambiente.mjs';
import { ACCORPAMENTO, RIPIEGO_OGNI, creaAggiornamenti } from '../../main/resources/static/js/aggiornamenti.js';
import { RIPRESA_VALIDA_MS, RITARDO_ANNUNCIO_MS, indirizzoImpronta, seguiDatiDellaPagina, seguiPagina }
    from '../../main/resources/static/js/pagina-aggiornata.js';

const INDIRIZZO = 'https://picus.test/richieste/r1?da=coda';
/** Stato del flusso come lo chiede la pagina nel momento in cui deciderebbe di ricaricarsi. */
const COLLEGATO = () => true;
const GIU = () => false;

function memoriaFinta() {
    const valori = new Map();
    return {
        valori,
        getItem: chiave => valori.get(chiave) ?? null,
        setItem: (chiave, valore) => valori.set(chiave, String(valore)),
        removeItem: chiave => valori.delete(chiave)
    };
}

/**
 * Pagina con main, un campo, un pulsante con id e uno senza; il test sceglie focus, dialoghi ed errori. Il server
 * finto risponde alle riletture con la sua impronta; con {@code serverVero} la rilettura passa da fetch. Con
 * {@code aggiornamenti} la pagina si iscrive anche a quelli veri e il suo avviso arriva alla loro testata.
 */
function pagina(t, {
    memoria = memoriaFinta(), adesso = 1_000, impronta = 'i1', serverVero = false, aggiornamenti = null
} = {}) {
    const body = new NodoFinto('body');
    const principale = new NodoFinto('main', { id: 'contenuto' });
    if (impronta) principale.setAttribute('data-impronta', impronta);
    const campo = new NodoFinto('input', { id: 'proposta-luogo' });
    const conId = new NodoFinto('button', { id: 'menu-annulla' });
    const senzaId = new NodoFinto('button');
    const errore = Object.assign(new NodoFinto('p', { classe: 'picus-errore' }), { hidden: true });
    const annuncio = new NodoFinto('p');
    annuncio.setAttribute('data-aggiornamenti-annuncio', '');
    principale.append(campo, conId, senzaId, errore);
    body.append(annuncio, principale);
    const documento = {
        body, activeElement: body, location: new URL(INDIRIZZO),
        querySelector: selettore => (selettore === ':popover-open' ? null : body.querySelector(selettore)),
        getElementById: id => body.querySelector('#' + id)
    };
    sostituisciGlobale(t, 'document', documento);
    const iscrizioni = [];
    const esiti = { ricariche: 0, indietro: 0 };
    // Con una promessa in {@code risposta} la rilettura resta in corso finché il test non la risolve.
    const server = { impronta: 'i1', riletture: 0, risposta: null };
    const rileggi = async () => {
        server.riletture += 1;
        await server.risposta;
        return server.impronta;
    };
    seguiPagina('richieste', 'r1', {
        documento, memoria, adesso: () => adesso,
        ricarica: () => { esiti.ricariche += 1; },
        indietro: () => {
            esiti.indietro += 1;
            aggiornamenti?.segnalaIndietro();
        },
        segui: (argomenti, aggiorna, opzioni) => {
            iscrizioni.push({ argomenti, aggiorna, opzioni });
            return aggiornamenti ? aggiornamenti.iscrivi(argomenti, aggiorna, opzioni) : () => {};
        },
        ...(serverVero ? {} : { rileggi })
    });
    const segnale = (occasione = { chiesta: false, segnale: true, automatica: true, collegato: COLLEGATO }) =>
        iscrizioni[0].aggiorna(occasione);
    const riallinea = (altro = {}) =>
        iscrizioni[0].aggiorna({ chiesta: false, segnale: false, automatica: true, collegato: COLLEGATO, ...altro });
    const evento = (tipo, isTrusted = true) => principale.dispatchEvent({ type: tipo, isTrusted });
    return {
        documento, conId, senzaId, errore, annuncio, iscrizioni, esiti, segnale, riallinea, evento, memoria, server
    };
}

test('la pagina segue la sua risorsa e senza nulla in corso si ricarica da sola', t => {
    const p = pagina(t);
    assert.deepEqual(p.iscrizioni.map(({ argomenti, opzioni }) => [argomenti, opzioni]), [['richieste', { id: 'r1' }]]);
    p.segnale();
    assert.deepEqual(p.esiti, { ricariche: 1, indietro: 0 });
    assert.equal(p.server.riletture, 0, 'il segnale dice già che la risorsa è cambiata');
});

test('un riallineamento con la stessa impronta lascia ferme la pagina e il flusso', async t => {
    const p = pagina(t);
    await p.riallinea();
    assert.equal(p.server.riletture, 1);
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 0 });
});

test('un riallineamento con un’impronta diversa vale come un segnale', async t => {
    const p = pagina(t);
    p.server.impronta = 'i2';
    await p.riallinea();
    assert.deepEqual(p.esiti, { ricariche: 1, indietro: 0 });

    p.evento('input');
    await p.riallinea();
    assert.deepEqual(p.esiti, { ricariche: 1, indietro: 1 }, 'con un campo toccato chiede «Ricarica»');
});

test('una pagina senza impronta non si verifica sul posto: il riallineamento chiede «Ricarica»', async t => {
    const p = pagina(t, { impronta: null });
    await p.riallinea();
    assert.equal(p.server.riletture, 0);
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });
});

test('il riallineamento legge solo l’impronta della pagina, come lettura automatica, senza l’HTML', async t => {
    const chiamate = [];
    let risposta = () => Response.json({ impronta: 'i1' });
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        chiamate.push({ url, opzioni });
        return risposta();
    });
    const p = pagina(t, { serverVero: true });

    await p.riallinea();
    assert.deepEqual(chiamate.map(({ url }) => url), ['/richieste/r1/impronta?da=coda'],
        'stesso percorso e stessi parametri della pagina');
    assert.equal(chiamate[0].opzioni.headers['X-Lettura-Automatica'], '1');
    assert.equal(chiamate[0].opzioni.headers.Accept, 'application/json');
    assert.equal(chiamate[0].opzioni.cache, 'no-store');
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 0 });

    const rinviata = () => Object.defineProperty(Response.json({}), 'redirected', { value: true });
    for (const guasta of [() => new Response('', { status: 503 }), rinviata]) {
        risposta = guasta;
        await assert.rejects(p.riallinea(), 'la lettura non riuscita finisce nel registro degli errori');
    }
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 0 }, 'senza l’impronta letta non cambia nulla');

    risposta = () => Response.json({ impronta: 'i2' });
    await p.riallinea();
    assert.deepEqual(p.esiti, { ricariche: 1, indietro: 0 }, 'un’impronta diversa è un cambiamento');

    risposta = () => new Response('', { status: 404 });
    await p.riallinea();
    assert.deepEqual(p.esiti, { ricariche: 2, indietro: 0 }, 'la richiesta che non si vede più è un cambiamento');
});

test('l’indirizzo dell’impronta segue il percorso della pagina e ne tiene i parametri', () => {
    assert.equal(indirizzoImpronta(new URL('https://picus.test/richieste/r1')), '/richieste/r1/impronta');
    assert.equal(indirizzoImpronta(new URL('https://picus.test/richieste/r1/?da=archivio')),
        '/richieste/r1/impronta?da=archivio');
});

test('un campo toccato e non inviato, un dialogo aperto o un errore in vista chiedono «Ricarica» invece', t => {
    const p = pagina(t);
    p.evento('input');
    p.segnale();
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });

    p.evento('submit');
    p.segnale();
    assert.equal(p.esiti.ricariche, 1, 'il campo inviato non ferma più la ricarica');

    const dialogo = Object.assign(new NodoFinto('dialog'), { open: true });
    p.documento.body.append(dialogo);
    p.segnale();
    assert.equal(p.esiti.indietro, 2);
    dialogo.remove();
    p.segnale();
    assert.equal(p.esiti.ricariche, 2);

    p.errore.hidden = false;
    p.errore.textContent = 'Data non valida';
    p.segnale();
    assert.equal(p.esiti.indietro, 3);
});

test('i valori scritti dagli script non contano come campi toccati', t => {
    const p = pagina(t);
    p.evento('change', false);
    p.segnale();
    assert.equal(p.esiti.ricariche, 1);
});

test('il fuoco portato con la tastiera su un elemento senza id ferma la ricarica; con l’id si ritrova dopo', t => {
    const p = pagina(t);
    p.senzaId.matches = selettore => selettore === ':focus-visible';
    p.documento.activeElement = p.senzaId;
    p.segnale();
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });

    p.conId.matches = selettore => selettore === ':focus-visible';
    p.documento.activeElement = p.conId;
    p.segnale();
    assert.equal(p.esiti.ricariche, 1);
    const ripresa = JSON.parse(p.memoria.getItem('picus.pagina-aggiornata'));
    assert.deepEqual(ripresa, { indirizzo: INDIRIZZO, focus: 'menu-annulla', ora: 1_000 });
});

test('«Ricarica» della testata ricarica sempre, anche con un campo toccato', t => {
    const p = pagina(t);
    p.evento('input');
    p.segnale({ chiesta: true });
    assert.deepEqual(p.esiti, { ricariche: 1, indietro: 0 });
});

/** EventSource finto per gli aggiornamenti veri: il test sceglie quali eventi arrivano. */
class FlussoFinto extends EventTarget {
    readyState = 0;

    close() {
        this.readyState = 2;
    }

    invia(nome) {
        this.readyState = 1;
        this.dispatchEvent(new Event(nome));
    }
}

/** Aggiornamenti veri con flussi finti, timer finti e una testata ridotta all'avviso «Non aggiornato». */
function aggiornamentiVeri(t) {
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const flussi = [];
    const avviso = { hidden: true, querySelector: () => null };
    const testata = Object.assign(new EventTarget(), {
        visibilityState: 'visible', defaultView: new EventTarget(),
        querySelector: selettore => (selettore === '[data-aggiornamenti-fermi]' ? avviso : null)
    });
    const aggiornamenti = creaAggiornamenti({
        documento: testata,
        apri: () => {
            const flusso = new FlussoFinto();
            flussi.push(flusso);
            return flusso;
        },
        verifica: async () => ({ nonLette: 0 }),
        casuale: () => 0
    });
    return { aggiornamenti, flussi, avviso };
}

/** Fa passare il tempo dei timer finti e lascia finire le riletture partite. */
async function avanza(t, ms) {
    t.mock.timers.tick(ms);
    await prossimoGiro();
}

test('dopo «sostituito» nessun ciclo del ripiego ricarica la pagina o riapre il flusso: le novità chiedono «Ricarica»',
    async t => {
        const { aggiornamenti, flussi, avviso } = aggiornamentiVeri(t);
        const p = pagina(t, { aggiornamenti });
        aggiornamenti.avvia();
        flussi[0].invia('pronto');
        await avanza(t, ACCORPAMENTO);

        p.server.impronta = 'i2';
        flussi[0].invia('sostituito');
        await avanza(t, ACCORPAMENTO);
        assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });
        assert.equal(avviso.hidden, false);

        for (let ciclo = 0; ciclo < 3; ciclo++) {
            await avanza(t, RIPIEGO_OGNI);
            await avanza(t, ACCORPAMENTO);
        }
        assert.equal(p.server.riletture, 5, 'il ripiego rilegge in background ogni minuto');
        assert.equal(p.esiti.ricariche, 0, 'nessun ciclo ricarica la pagina');
        assert.equal(flussi.length, 1, 'nessun ciclo riapre il flusso');
        assert.equal(avviso.hidden, false);

        aggiornamenti.ricarica();
        await avanza(t, ACCORPAMENTO);
        assert.equal(p.esiti.ricariche, 1, '«Ricarica» ricarica la pagina');
    });

test('se «sostituito» arriva mentre il pronto rilegge l’impronta, la risposta cambiata chiede «Ricarica»',
    async t => {
        const { aggiornamenti, flussi, avviso } = aggiornamentiVeri(t);
        const p = pagina(t, { aggiornamenti });
        let rispondi;
        p.server.risposta = new Promise(fatto => { rispondi = fatto; });
        aggiornamenti.avvia();
        flussi[0].invia('pronto');
        await avanza(t, ACCORPAMENTO);
        assert.equal(p.server.riletture, 1, 'la rilettura del pronto è in corso');

        flussi[0].invia('sostituito');
        p.server.impronta = 'i2';
        rispondi();
        await avanza(t, 0);
        assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 }, 'il flusso è giù quando la pagina deciderebbe');
        assert.equal(avviso.hidden, false);

        await avanza(t, ACCORPAMENTO);
        assert.equal(p.esiti.ricariche, 0, 'neppure la rilettura del ripiego ricarica');
        assert.equal(flussi.length, 1);
        aggiornamenti.ricarica();
        await avanza(t, ACCORPAMENTO);
        assert.equal(p.esiti.ricariche, 1, 'solo «Ricarica» ricarica');
    });

test('senza flusso una rilettura senza impronta, o della pagina che non si vede più, chiede «Ricarica»', async t => {
    const p = pagina(t);
    p.server.impronta = null;
    await p.riallinea({ collegato: GIU });
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });
});

test('senza flusso neppure un segnale ricarica la pagina da solo', t => {
    const p = pagina(t);
    p.segnale({ chiesta: false, segnale: true, automatica: true, collegato: GIU });
    assert.deepEqual(p.esiti, { ricariche: 0, indietro: 1 });
});

test('«Ricarica» ricarica la pagina con il flusso collegato e senza', async t => {
    const p = pagina(t);
    p.evento('input');
    await p.segnale({ chiesta: true, segnale: false, automatica: false, collegato: COLLEGATO });
    await p.segnale({ chiesta: true, segnale: false, automatica: false, collegato: GIU });
    assert.deepEqual(p.esiti, { ricariche: 2, indietro: 0 });
});

test('dopo una ricarica automatica il fuoco torna sull’elemento di prima e si annuncia la pagina aggiornata', t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const memoria = memoriaFinta();
    memoria.setItem('picus.pagina-aggiornata', JSON.stringify({ indirizzo: INDIRIZZO, focus: 'menu-annulla', ora: 500 }));
    const p = pagina(t, { memoria });
    assert.equal(p.documento.activeElement, p.conId);
    assert.equal(memoria.valori.size, 0, 'la ripresa vale una volta sola');
    t.mock.timers.tick(RITARDO_ANNUNCIO_MS);
    assert.equal(p.annuncio.textContent, 'Pagina aggiornata.');
});

test('una ripresa vecchia o di un’altra pagina non sposta il fuoco', t => {
    for (const ripresa of [
        { indirizzo: INDIRIZZO, focus: 'menu-annulla', ora: 1_000 - RIPRESA_VALIDA_MS - 1 },
        { indirizzo: 'https://picus.test/richieste/r2', focus: 'menu-annulla', ora: 1_000 }
    ]) {
        const memoria = memoriaFinta();
        memoria.setItem('picus.pagina-aggiornata', JSON.stringify(ripresa));
        const p = pagina(t, { memoria });
        assert.equal(p.documento.activeElement, p.documento.body, ripresa.indirizzo + ' alle ' + ripresa.ora);
    }
});

/**
 * Dati letti dopo il caricamento, come gli erogatori compatibili di una richiesta: un segnale di altri argomenti li
 * rilegge e la pagina si ricarica solo se sono cambiati.
 */
function datiSeguiti(t, { mostrati = [{ id: 'e1' }], letti = mostrati, campoToccato = false } = {}) {
    const body = new NodoFinto('body');
    const principale = new NodoFinto('main', { id: 'contenuto' });
    body.append(principale);
    const documento = {
        body, activeElement: body, location: new URL(INDIRIZZO),
        querySelector: selettore => (selettore === ':popover-open' ? null : body.querySelector(selettore))
    };
    sostituisciGlobale(t, 'document', documento);
    const esiti = { ricariche: 0, indietro: 0, letture: 0, iscrizioni: [] };
    const server = { letti };
    esiti.seguiti = seguiDatiDellaPagina(['catalogo', 'utenze'], async () => {
        esiti.letture += 1;
        if (server.letti instanceof Error) throw server.letti;
        return server.letti;
    }, principale, {
        documento, memoria: memoriaFinta(), adesso: () => 1_000,
        ricarica: () => { esiti.ricariche += 1; },
        indietro: () => { esiti.indietro += 1; },
        segui: (argomenti, aggiorna, opzioni) => {
            esiti.iscrizioni.push({ argomenti, opzioni });
            esiti.aggiorna = aggiorna;
            return () => {};
        }
    });
    if (campoToccato) principale.dispatchEvent({ type: 'input', isTrusted: true });
    return { esiti, server, mostra: () => esiti.seguiti.mostrati(mostrati) };
}

test('dati seguiti: si iscrive a catalogo e utenze senza filtrare per risorsa', t => {
    const { esiti } = datiSeguiti(t);
    assert.deepEqual(esiti.iscrizioni.map(i => i.argomenti), [['catalogo', 'utenze']]);
    assert.equal(esiti.iscrizioni[0].opzioni, undefined);
});

test('dati seguiti: con gli stessi dati la pagina resta com’è', async t => {
    const { esiti, mostra } = datiSeguiti(t, { letti: [{ id: 'e1' }] });
    await mostra();
    await esiti.aggiorna({ segnale: true, collegato: COLLEGATO });
    await esiti.aggiorna({ segnale: false, collegato: COLLEGATO });
    assert.equal(esiti.letture, 2);
    assert.deepEqual([esiti.ricariche, esiti.indietro], [0, 0]);
});

test('dati seguiti: dati cambiati ricaricano la pagina con il flusso collegato', async t => {
    const { esiti, mostra } = datiSeguiti(t, { letti: [{ id: 'e1' }, { id: 'e2' }] });
    await mostra();
    await esiti.aggiorna({ segnale: true, collegato: COLLEGATO });
    assert.deepEqual([esiti.ricariche, esiti.indietro], [1, 0]);
});

test('dati seguiti: senza flusso o con un campo toccato mostra «Non aggiornato» invece di ricaricare', async t => {
    const giu = datiSeguiti(t, { letti: [] });
    await giu.mostra();
    await giu.esiti.aggiorna({ segnale: false, collegato: GIU });
    assert.deepEqual([giu.esiti.ricariche, giu.esiti.indietro], [0, 1]);
    const toccata = datiSeguiti(t, { letti: [], campoToccato: true });
    await toccata.mostra();
    await toccata.esiti.aggiorna({ segnale: true, collegato: COLLEGATO });
    assert.deepEqual([toccata.esiti.ricariche, toccata.esiti.indietro], [0, 1]);
});

test('dati seguiti: la ricarica chiesta non rilegge e un errore di lettura non cambia la pagina', async t => {
    const { esiti, server, mostra } = datiSeguiti(t);
    await mostra();
    await esiti.aggiorna({ chiesta: true, collegato: COLLEGATO });
    assert.equal(esiti.letture, 0);
    server.letti = new Error('409');
    await esiti.aggiorna({ segnale: true, collegato: COLLEGATO });
    assert.deepEqual([esiti.letture, esiti.ricariche, esiti.indietro], [1, 0, 0]);
});

test('dati seguiti: un segnale arrivato prima che la pagina mostri i dati si controlla appena li mostra', async t => {
    // La pagina ha già letto la vecchia lista e attende le altre risposte quando arriva il segnale.
    const { esiti, server, mostra } = datiSeguiti(t, { mostrati: [{ id: 'e1' }] });
    server.letti = [{ id: 'e1' }, { id: 'e2' }];
    await esiti.aggiorna({ segnale: true, collegato: COLLEGATO });
    assert.equal(esiti.letture, 0, 'senza i dati mostrati non c’è nulla da confrontare');
    await mostra();
    assert.deepEqual([esiti.letture, esiti.ricariche, esiti.indietro], [1, 1, 0]);
});

test('dati seguiti: senza segnali in attesa mostrare i dati non li rilegge', async t => {
    const { esiti, mostra } = datiSeguiti(t);
    await mostra();
    assert.deepEqual([esiti.letture, esiti.ricariche, esiti.indietro], [0, 0, 0]);
});
