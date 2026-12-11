/*
 * Elenco chiesto al server una pagina alla volta (PERF-006): ricerca, filtri, ordine e numero della pagina diventano
 * parametri della richiesta, così valgono su tutto l'elenco. Si verificano i parametri inviati, i controlli di pagina,
 * il riepilogo, le risposte superate, gli errori, il ripristino dello stato e la lettura di tutte le pagine per chi
 * usa un elenco come rubrica. Il DOM è quello minimo condiviso dai test dell'interfaccia.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { ATTESA_AZIONE_MS, DIMENSIONE_MASSIMA, ElencoIncompleto, ElencoPaginato, leggiTutteLePagine }
    from '../../main/resources/static/js/elenco-paginato.js';

/** Documento finto; {@code posti} associa un selettore al nodo che la pagina avrebbe in quel punto. */
function installaDocumento(t, posti = {}) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const documento = { activeElement: null, createElement: tag => new NodoFinto(tag),
        querySelector: selettore => posti[selettore] ?? null };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document));
    return documento;
}

/** Righe da mostrare: un articolo per elemento, con il suo testo. */
const righe = (...testi) => testi.map(testo => Object.assign(new NodoFinto('article'), { textContent: testo }));

/** Elenco con una funzione di lettura che registra i parametri e risponde con la pagina restituita dal caso. */
function elenco(t, rispondi, opzioni = {}, posti = {}) {
    installaDocumento(t, posti);
    const contenitore = new NodoFinto('div', { id: 'prova' });
    const richieste = [];
    const vista = new ElencoPaginato(contenitore, {
        leggi: async parametri => {
            richieste.push(Object.fromEntries(parametri));
            return rispondi(parametri, richieste.length);
        },
        nomi: ['scheda', 'schede'],
        filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: [['APERTA', 'Aperta'], ['CHIUSA', 'Chiusa']] }],
        ordine: { iniziale: 'recenti', voci: [['recenti', 'Più recenti'], ['meno-recenti', 'Meno recenti']] },
        ...opzioni
    });
    const testi = () => vista.voci.children.map(riga => riga.textContent);
    return { contenitore, vista, richieste, testi };
}

/** Pagina da 20 di un elenco di 45 schede. */
function pagina45(parametri) {
    const numero = Number(parametri.get('pagina'));
    const quante = Math.min(20, 45 - numero * 20);
    return { righe: righe(...Array.from({ length: Math.max(quante, 0) }, (_, i) => `Scheda ${numero * 20 + i + 1}`)),
        pagina: numero, dimensione: 20, totale: 45 };
}

test('pagina, testo, filtri e ordine diventano parametri della richiesta e la ricerca riparte dalla prima pagina', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const { vista, richieste, testi } = elenco(t, pagina45);

    await vista.carica();
    assert.deepEqual(richieste.at(-1), { pagina: '0', ordine: 'recenti' });
    assert.equal(testi().length, 20);
    assert.equal(vista.riepilogo.textContent, '1–20 di 45 schede');
    assert.equal(vista.etichettaPagina.textContent, 'Pagina 1 di 3');
    assert.equal(vista.precedente.disabled, true);
    assert.equal(vista.successiva.disabled, false);
    assert.equal(vista.pagine.hidden, false);

    await vista.successiva.dispatch('click');
    await vista.successiva.dispatch('click');
    assert.deepEqual(richieste.at(-1), { pagina: '2', ordine: 'recenti' });
    assert.deepEqual(testi(), ['Scheda 41', 'Scheda 42', 'Scheda 43', 'Scheda 44', 'Scheda 45']);
    assert.equal(vista.riepilogo.textContent, '41–45 di 45 schede');
    assert.equal(vista.successiva.disabled, true);
    assert.equal(document.activeElement, vista.riepilogo, 'dopo il cambio di pagina il fuoco va al riepilogo');

    vista.ricerca.value = '  Rossi ';
    await vista.ricerca.dispatch('input');
    assert.equal(richieste.length, 3, 'la ricerca attende che si smetta di scrivere');
    t.mock.timers.tick(300);
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(richieste.at(-1), { pagina: '0', testo: 'Rossi', ordine: 'recenti' });

    vista.filtri.get('stato').value = 'CHIUSA';
    await vista.filtri.get('stato').dispatch('change');
    vista.ordine.value = 'meno-recenti';
    await vista.ordine.dispatch('change');
    assert.deepEqual(richieste.at(-1), { pagina: '0', testo: 'Rossi', stato: 'CHIUSA', ordine: 'meno-recenti' });
    assert.equal(vista.azzera.hidden, false);

    await vista.azzera.dispatch('click');
    assert.deepEqual(richieste.at(-1), { pagina: '0', ordine: 'meno-recenti' });
    assert.equal(vista.azzera.hidden, true);
});

test('una risposta superata da una richiesta più recente non si mostra e non arriva a primaDiMostrare', async t => {
    const attese = [Promise.withResolvers(), Promise.withResolvers()];
    const mostrate = [];
    const { vista, testi } = elenco(t, (parametri, numero) => attese[numero - 1].promise,
        { primaDiMostrare: pagina => mostrate.push(pagina.pagina) });

    const prima = vista.carica();
    const seconda = vista.vaiA(1);
    attese[1].resolve({ righe: righe('Nuova'), pagina: 1, dimensione: 1, totale: 2 });
    await seconda;
    attese[0].resolve({ righe: righe('Vecchia'), pagina: 0, dimensione: 1, totale: 2 });
    await prima;

    assert.deepEqual(testi(), ['Nuova']);
    assert.deepEqual(mostrate, [1]);
    assert.equal(vista.contenitore.getAttribute('aria-busy'), 'false');
});

test('un filtro cambiato in fretta annulla la lettura precedente, e il suo errore non arriva né all’elenco né a chi rilegge', async t => {
    const segnali = [];
    const contenitore = (installaDocumento(t, {}), new NodoFinto('div', { id: 'prova' }));
    const attese = [Promise.withResolvers(), Promise.withResolvers()];
    const vista = new ElencoPaginato(contenitore, {
        leggi: (parametri, { signal }) => {
            segnali.push(signal);
            const attesa = attese[segnali.length - 1];
            signal.addEventListener('abort', () => attesa.reject(signal.reason));
            return attesa.promise;
        }
    });

    const rilettura = vista.aggiorna({ automatica: true });
    const nuova = vista.vaiA(0);
    assert.equal(segnali[0].aborted, true, 'la lettura superata si annulla in rete');
    assert.equal(segnali[1].aborted, false);
    await rilettura;
    attese[1].resolve({ righe: righe('Filtrata'), pagina: 0, dimensione: 20, totale: 1 });
    await nuova;

    assert.deepEqual(vista.voci.children.map(riga => riga.textContent), ['Filtrata']);
    assert.equal(vista.problema.hidden, true, 'l’annullamento non è un errore da mostrare');
});

test('una pagina che non esiste più riporta all’ultima; un elenco vuoto distingue assenza e filtri senza risultati', async t => {
    const { vista, richieste, testi } = elenco(t, parametri => (Number(parametri.get('pagina')) >= 2
        ? { righe: [], pagina: Number(parametri.get('pagina')), dimensione: 2, totale: 3 }
        : { righe: righe('A', 'B').slice(0, 3 - Number(parametri.get('pagina')) * 2), pagina: Number(parametri.get('pagina')),
            dimensione: 2, totale: 3 }), { vuoto: 'Nessuna scheda inviata.' });

    await vista.vaiA(4);
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(richieste.map(r => r.pagina), ['4', '1']);
    assert.deepEqual(testi(), ['A']);
    assert.equal(vista.etichettaPagina.textContent, 'Pagina 2 di 2');

    vista.mostra({ righe: [], pagina: 0, dimensione: 20, totale: 0 });
    assert.equal(vista.vuoto.hidden, false);
    assert.equal(vista.vuoto.textContent, 'Nessuna scheda inviata.');
    assert.equal(vista.strumenti.hidden, true, 'senza elementi né filtri la ricerca resta nascosta');
    assert.equal(vista.pagine.hidden, true);

    vista.ricerca.value = 'zzz';
    vista.mostra({ righe: [], pagina: 0, dimensione: 20, totale: 0 });
    assert.equal(vista.vuoto.textContent, 'Nessun risultato con questi filtri.');
    assert.equal(vista.strumenti.hidden, false);
});

test('un errore mostra il messaggio e Riprova; con la sessione scaduta anche il collegamento per accedere', async t => {
    let esito = new ErroreHttp(401, {});
    const { vista, testi } = elenco(t, () => {
        if (esito) throw esito;
        return { righe: righe('Tornata'), pagina: 0, dimensione: 20, totale: 1 };
    });

    await vista.carica();
    assert.equal(vista.problema.hidden, false);
    assert.match(vista.problema.textContent, /sessione è terminata/);
    assert.match(vista.problema.textContent, /Accedi di nuovo/);
    assert.equal(vista.voci.hidden, true);

    esito = new TypeError('Failed to fetch');
    await vista.carica();
    assert.match(vista.problema.textContent, /Connessione interrotta/);
    assert.doesNotMatch(vista.problema.textContent, /Accedi di nuovo/);

    esito = null;
    await vista.problema.querySelector('button').dispatch('click');
    assert.equal(vista.problema.hidden, true);
    assert.deepEqual(testi(), ['Tornata']);
});

test('con una chiave di stato ricerca, filtro, ordine e pagina si ritrovano riaprendo la vista, solo se ancora ammessi', async t => {
    const memoria = new Map();
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
    Object.defineProperty(globalThis, 'sessionStorage', {
        configurable: true,
        value: { getItem: chiave => memoria.get(chiave) ?? null, setItem: (chiave, valore) => memoria.set(chiave, valore) }
    });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'sessionStorage', precedente) : delete globalThis.sessionStorage));

    const { vista } = elenco(t, pagina45, { chiaveStato: 'prova.elenco' });
    vista.ricerca.value = 'Rossi';
    vista.filtri.get('stato').value = 'APERTA';
    vista.ordine.value = 'meno-recenti';
    await vista.vaiA(1);

    const { vista: riaperta, richieste } = elenco(t, pagina45, { chiaveStato: 'prova.elenco' });
    assert.equal(riaperta.ricerca.value, 'Rossi');
    assert.equal(riaperta.filtri.get('stato').value, 'APERTA');
    assert.equal(riaperta.ordine.value, 'meno-recenti');
    await riaperta.carica();
    assert.deepEqual(richieste.at(-1), { pagina: '1', testo: 'Rossi', stato: 'APERTA', ordine: 'meno-recenti' });

    memoria.set('prova.elenco', JSON.stringify({ testo: 'x', pagina: 0, ordine: 'inventato', filtri: { stato: 'SOSPESA' } }));
    const { vista: alterata } = elenco(t, pagina45, { chiaveStato: 'prova.elenco' });
    assert.equal(alterata.filtri.get('stato').value, '');
    assert.equal(alterata.ordine.value, 'recenti');
});

/** Elenco con il posto {@code data-ordine} nella testata della vista, come la coda del Banco. */
function elencoConTestata(t, rispondi, opzioni = {}) {
    const testata = new NodoFinto('div', { classe: 'picus-actions' });
    testata.append(new NodoFinto('button', { classe: 'btn-aggiorna' }));
    const { vista, richieste } = elenco(t, rispondi, {
        filtri: [], ordine: { iniziale: 'meno-recenti', voci: [['recenti', 'Più recenti'], ['meno-recenti', 'Meno recenti']] },
        ...opzioni
    }, { '[data-ordine="prova"]': testata });
    const pulsanti = () => testata.children[0].children;
    const premuti = () => pulsanti().map(voce => [voce.textContent, voce.getAttribute('aria-pressed')]);
    return { vista, testata, richieste, pulsanti, premuti };
}

test('con il posto data-ordine l’ordine diventa due pulsanti nella testata, prima dell’aggiornamento', async t => {
    const { vista, testata, richieste, pulsanti, premuti } = elencoConTestata(t, pagina45);

    const gruppo = testata.children[0];
    assert.ok(gruppo.classList.contains('segmenti'));
    assert.equal(gruppo.getAttribute('role'), 'group');
    assert.equal(gruppo.getAttribute('aria-label'), 'Ordina');
    assert.ok(testata.children[1].classList.contains('btn-aggiorna'), 'il pulsante di aggiornamento resta dopo');
    assert.deepEqual(pulsanti().map(voce => voce.type), ['button', 'button']);
    assert.deepEqual(premuti(), [['Più recenti', 'false'], ['Meno recenti', 'true']], 'premuto quello iniziale');
    assert.equal(vista.strumenti.querySelector('.list-sort'), null, 'nessun menu dell’ordine tra i filtri');
    assert.equal(vista.strumenti.querySelector('.list-filters').hidden, true, 'senza altri filtri la scatola è nascosta');

    await vista.carica();
    assert.deepEqual(richieste.at(-1), { pagina: '0', ordine: 'meno-recenti' });
});

test('un clic sull’altro ordine lo invia dalla prima pagina; sul pulsante già premuto non chiede nulla', async t => {
    const { vista, richieste, pulsanti, premuti } = elencoConTestata(t, pagina45);
    await vista.vaiA(2);
    assert.deepEqual(richieste.at(-1), { pagina: '2', ordine: 'meno-recenti' });

    await pulsanti()[0].dispatch('click');
    assert.deepEqual(richieste.at(-1), { pagina: '0', ordine: 'recenti' });
    assert.deepEqual(premuti(), [['Più recenti', 'true'], ['Meno recenti', 'false']]);
    assert.equal(vista.ordine.value, 'recenti');

    const prima = richieste.length;
    await pulsanti()[0].dispatch('click');
    assert.equal(richieste.length, prima, 'l’ordine in uso non ricarica l’elenco');
});

test('i pulsanti dell’ordine seguono lo stato salvato e si nascondono quando non c’è nulla da ordinare', async t => {
    const memoria = new Map([['prova.testata', JSON.stringify({ pagina: 0, ordine: 'recenti' })]]);
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
    Object.defineProperty(globalThis, 'sessionStorage', {
        configurable: true,
        value: { getItem: chiave => memoria.get(chiave) ?? null, setItem: (chiave, valore) => memoria.set(chiave, valore) }
    });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'sessionStorage', precedente) : delete globalThis.sessionStorage));

    let totale = 1;
    const { vista, testata, richieste, premuti } = elencoConTestata(t, parametri => ({
        righe: righe(...Array.from({ length: totale }, (_, i) => `Richiesta ${i + 1}`)),
        pagina: Number(parametri.get('pagina')), dimensione: 20, totale
    }), { chiaveStato: 'prova.testata' });
    assert.deepEqual(premuti(), [['Più recenti', 'true'], ['Meno recenti', 'false']], 'ripristinato prima di leggere');

    await vista.carica();
    assert.deepEqual(richieste.at(-1), { pagina: '0', ordine: 'recenti' });
    assert.equal(testata.children[0].hidden, true, 'una sola richiesta non si ordina');

    totale = 2;
    await vista.carica();
    assert.equal(testata.children[0].hidden, false);
});

test('con il periodo le date «Dal» e «Al» diventano parametri, si limitano a vicenda e si cancellano con i filtri', async t => {
    const memoria = new Map();
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
    Object.defineProperty(globalThis, 'sessionStorage', {
        configurable: true,
        value: { getItem: chiave => memoria.get(chiave) ?? null, setItem: (chiave, valore) => memoria.set(chiave, valore) }
    });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'sessionStorage', precedente) : delete globalThis.sessionStorage));

    const { vista, richieste } = elenco(t, pagina45, { periodo: true, chiaveStato: 'prova.periodo' });
    const [dal, al] = ['dal', 'al'].map(chiave => vista.date.get(chiave));
    assert.equal(dal.type, 'date');
    await vista.vaiA(2);
    dal.value = '2026-03-01';
    await dal.dispatch('change');
    assert.deepEqual(richieste.at(-1), { pagina: '0', dal: '2026-03-01', ordine: 'recenti' }, 'una nuova data riparte dalla prima pagina');
    assert.equal(al.min, '2026-03-01');
    al.value = '2026-03-31';
    await al.dispatch('change');
    assert.equal(dal.max, '2026-03-31');
    assert.equal(vista.filtrato, true);
    assert.equal(vista.azzera.hidden, false);

    memoria.set('prova.periodo', JSON.stringify({ date: { dal: '2026-03-01', al: '31/03/2026' } }));
    const { vista: riaperta } = elenco(t, pagina45, { periodo: true, chiaveStato: 'prova.periodo' });
    assert.equal(riaperta.date.get('dal').value, '2026-03-01');
    assert.equal(riaperta.date.get('al').value, '', 'una data in un’altra forma non si ripristina');

    await vista.cancellaFiltri();
    assert.deepEqual(richieste.at(-1), { pagina: '0', ordine: 'recenti' });
    assert.equal(dal.max, '');
    assert.equal(al.min, '');
});

test('senza periodo l’elenco non mostra date e non le invia', async t => {
    const { vista, richieste } = elenco(t, pagina45);
    await vista.carica();
    assert.equal(vista.date.size, 0);
    assert.deepEqual(richieste.at(-1), { pagina: '0', ordine: 'recenti' });
});

test('le scelte di un filtro si aggiornano con la pagina e mantengono quella attuale se ancora presente', t => {
    const { vista } = elenco(t, pagina45);
    const anno = () => vista.filtri.get('stato');

    vista.vociFiltro('stato', [['2025', '2025'], ['2024', '2024']]);
    anno().value = '2024';
    vista.vociFiltro('stato', [['2026', '2026'], ['2024', '2024']]);
    assert.equal(anno().value, '2024');
    assert.deepEqual(anno().children.map(opzione => opzione.value), ['', '2026', '2024']);
    vista.vociFiltro('stato', [['2026', '2026']]);
    assert.equal(anno().value, '');
});

test('un filtro a pillole sta sotto la ricerca, invia la voce premuta, mostra i conteggi e si azzera con i filtri', async t => {
    const { vista, richieste } = elenco(t, pagina45, {
        filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: [['APERTA', 'Aperte'], ['CHIUSA', 'Chiuse']], pillole: true }],
        ordine: null
    });
    const gruppo = vista.strumenti.children.at(-1);
    const pillole = () => gruppo.children;
    const premute = () => pillole().map(voce => voce.getAttribute('aria-pressed'));

    assert.equal(gruppo.className, 'list-pills');
    assert.equal(gruppo.getAttribute('role'), 'group');
    assert.equal(gruppo.getAttribute('aria-label'), 'Stato');
    assert.equal(vista.strumenti.children[1].hidden, true, 'senza select la scatola dei filtri resta nascosta');
    assert.deepEqual(pillole().map(voce => voce.textContent), ['Tutti', 'Aperte', 'Chiuse']);
    assert.deepEqual(premute(), ['true', 'false', 'false']);

    vista.conteggiFiltro('stato', { '': 45, APERTA: 30, CHIUSA: '15' });
    assert.deepEqual(pillole().map(voce => voce.textContent), ['Tutti45', 'Aperte30', 'Chiuse15']);
    vista.conteggiFiltro('stato', { '': 45, APERTA: 'molte' });
    assert.deepEqual(pillole().map(voce => voce.textContent), ['Tutti45', 'Aperte', 'Chiuse'], 'un conteggio non numerico non compare');

    await vista.vaiA(2);
    await pillole()[2].dispatch('click');
    assert.deepEqual(richieste.at(-1), { pagina: '0', stato: 'CHIUSA' }, 'una voce nuova riparte dalla prima pagina');
    assert.deepEqual(premute(), ['false', 'false', 'true']);
    assert.equal(vista.filtrato, true);
    const inviate = richieste.length;
    await pillole()[2].dispatch('click');
    assert.equal(richieste.length, inviate, 'la voce già premuta non rilegge l’elenco');

    vista.vociFiltro('stato', [['CHIUSA', 'Chiuse'], ['SOSPESA', 'Sospese']]);
    assert.deepEqual(premute(), ['false', 'true', 'false'], 'la voce scelta resta premuta se c’è ancora');

    await vista.cancellaFiltri();
    assert.deepEqual(richieste.at(-1), { pagina: '0' });
    assert.deepEqual(premute(), ['true', 'false', 'false']);
});

test('un filtro a pillole si ritrova riaprendo la vista solo con un valore ancora ammesso', async t => {
    const memoria = new Map();
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
    Object.defineProperty(globalThis, 'sessionStorage', {
        configurable: true,
        value: { getItem: chiave => memoria.get(chiave) ?? null, setItem: (chiave, valore) => memoria.set(chiave, valore) }
    });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'sessionStorage', precedente) : delete globalThis.sessionStorage));
    const opzioni = {
        chiaveStato: 'prova.pillole', ordine: null,
        filtri: [{ chiave: 'stato', etichetta: 'Stato', voci: [['APERTA', 'Aperte']], pillole: true }]
    };

    const { vista } = elenco(t, pagina45, opzioni);
    await vista.filtri.get('stato').voci.get('APERTA').pulsante.dispatch('click');
    const { vista: riaperta, richieste } = elenco(t, pagina45, opzioni);
    assert.equal(riaperta.filtri.get('stato').value, 'APERTA');
    await riaperta.carica();
    assert.deepEqual(richieste.at(-1), { pagina: '0', stato: 'APERTA' });

    memoria.set('prova.pillole', JSON.stringify({ filtri: { stato: 'SOSPESA' } }));
    const { vista: alterata } = elenco(t, pagina45, opzioni);
    assert.equal(alterata.filtri.get('stato').value, '');
});

/** Righe con un collegamento al dettaglio e un pulsante, come quelle delle richieste. */
function righeConAzioni(...ids) {
    return ids.map(id => {
        const riga = new NodoFinto('article');
        const collegamento = Object.assign(new NodoFinto('a'), { href: '/richieste/' + id, textContent: 'Richiesta ' + id });
        const azione = Object.assign(new NodoFinto('button'), { textContent: 'Prendi in carico' });
        riga.append(collegamento, azione);
        return riga;
    });
}

test('la rilettura automatica tiene filtri e pagina e riporta il fuoco sullo stesso controllo della stessa riga', async t => {
    let ids = ['r1', 'r2', 'r3'];
    const { vista, richieste } = elenco(t, parametri => ({
        righe: righeConAzioni(...ids), pagina: Number(parametri.get('pagina')), dimensione: 20, totale: ids.length
    }));
    await vista.carica();
    vista.filtri.get('stato').value = 'APERTA';
    await vista.vaiA(0);
    vista.voci.children[1].children[1].focus();

    ids = ['r0', 'r1', 'r2', 'r3'];
    await vista.aggiorna();
    assert.deepEqual(richieste.at(-1), { pagina: '0', stato: 'APERTA', ordine: 'recenti' });
    const riga = vista.voci.children[2];
    assert.equal(riga.children[0].href, '/richieste/r2', 'la riga di prima è scesa di un posto');
    assert.equal(document.activeElement, riga.children[1], 'il fuoco resta sul pulsante della stessa richiesta');

    ids = ['r0', 'r1', 'r3'];
    await vista.aggiorna();
    assert.equal(document.activeElement, vista.riepilogo, 'la riga è uscita: il fuoco va al riepilogo');
    assert.equal(vista.riepilogo.tabIndex, -1);
});

test('chi si sposta su un altro controllo durante la rilettura automatica resta lì, anche se la riga esce', async t => {
    let ids = ['r1', 'r2'];
    let trattieni = null;
    const { vista } = elenco(t, async parametri => {
        await trattieni;
        return { righe: righeConAzioni(...ids), pagina: Number(parametri.get('pagina')), dimensione: 20, totale: ids.length };
    });
    await vista.carica();
    const rileggiSpostandosi = async () => {
        let rilascia;
        trattieni = new Promise(resolve => { rilascia = resolve; });
        const lettura = vista.aggiorna();
        vista.ricerca.focus();
        rilascia();
        await lettura;
    };

    vista.voci.children[0].children[1].focus();
    await rileggiSpostandosi();
    assert.equal(document.activeElement, vista.ricerca, 'il fuoco resta nel campo di ricerca scelto durante l’attesa');

    vista.voci.children[0].children[1].focus();
    ids = ['r2'];
    await rileggiSpostandosi();
    assert.equal(document.activeElement, vista.ricerca, 'la riga è uscita, ma chi usa la pagina aveva già scelto altro');
});

test('chi passa a un’altra riga durante la rilettura automatica resta su quella riga ridisegnata', async t => {
    let trattieni = null;
    const { vista } = elenco(t, async parametri => {
        await trattieni;
        return { righe: righeConAzioni('r1', 'r2'), pagina: Number(parametri.get('pagina')), dimensione: 20, totale: 2 };
    });
    await vista.carica();
    // Come nel browser: togliere le righe con il fuoco lo riporta al body.
    document.body = new NodoFinto('body');
    const sostituisci = vista.voci.replaceChildren.bind(vista.voci);
    vista.voci.replaceChildren = (...nodi) => {
        const perso = vista.voci.contains(document.activeElement);
        sostituisci(...nodi);
        if (perso) document.activeElement = document.body;
    };
    const collegamento = indice => vista.voci.children[indice].children[0];

    collegamento(0).focus();
    let rilascia;
    trattieni = new Promise(resolve => { rilascia = resolve; });
    const lettura = vista.aggiorna();
    collegamento(1).focus();
    rilascia();
    await lettura;
    assert.equal(document.activeElement, collegamento(1), 'il fuoco resta sulla seconda richiesta, scelta durante l’attesa');
});

test('una rilettura automatica non riuscita lascia l’elenco com’è e rilancia l’errore', async t => {
    let guasto = false;
    const { vista, testi } = elenco(t, () => {
        if (guasto) throw new ErroreHttp(503, 'Servizio non disponibile');
        return { righe: righe('Scheda 1'), pagina: 0, dimensione: 20, totale: 1 };
    });
    await vista.carica();
    guasto = true;
    await assert.rejects(vista.aggiorna(), { stato: 503 });
    assert.deepEqual(testi(), ['Scheda 1']);
    assert.equal(vista.problema.hidden, true, 'nessun messaggio di errore al posto dell’elenco');
});

test('con un’azione di una riga in corso la rilettura automatica aspetta che finisca', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const { vista, richieste } = elenco(t, () => ({ righe: righeConAzioni('r1'), pagina: 0, dimensione: 20, totale: 1 }));
    await vista.carica();
    const azione = vista.voci.children[0].children[1];
    azione.disabled = true;

    await vista.aggiorna();
    assert.equal(richieste.length, 1, 'il pulsante disattivato aspetta il server o una conferma');
    t.mock.timers.tick(ATTESA_AZIONE_MS);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(richieste.length, 1, 'ancora in corso: si aspetta di nuovo');

    azione.disabled = false;
    t.mock.timers.tick(ATTESA_AZIONE_MS);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(richieste.length, 2);
});

test('la rilettura automatica arriva come tale a leggi e a primaDiMostrare, anche dopo l’attesa di un’azione', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const letture = [];
    const mostrate = [];
    const { vista } = elenco(t, null, {
        leggi: async (parametri, { automatica, signal }) => {
            assert.ok(signal instanceof AbortSignal, 'ogni lettura riceve il segnale con cui annullarla');
            letture.push({ automatica });
            return { righe: righeConAzioni('r1'), pagina: 0, dimensione: 20, totale: 1 };
        },
        primaDiMostrare: (pagina, opzioni) => { mostrate.push(opzioni); }
    });
    await vista.carica();
    await vista.aggiorna({ chiesta: false, automatica: true });
    await vista.aggiorna({ chiesta: true, automatica: false });
    const azione = vista.voci.children[0].children[1];
    azione.disabled = true;
    await vista.aggiorna({ chiesta: false, automatica: true });
    azione.disabled = false;
    t.mock.timers.tick(ATTESA_AZIONE_MS);
    await new Promise(resolve => setImmediate(resolve));

    const attese = [false, true, false, true].map(automatica => ({ automatica }));
    assert.deepEqual(letture, attese, 'la lettura iniziale e quella chiesta con «Ricarica» sono attività dell’utente');
    assert.deepEqual(mostrate, attese);
});

test('leggiTutteLePagine chiede pagine da 100 finché ce ne sono e conserva l’ordine del server', async () => {
    const indirizzi = [];
    const elementi = await leggiTutteLePagine('/api/utenze/rubrica', { ruolo: 'OPT' }, async indirizzo => {
        indirizzi.push(indirizzo);
        const numero = Number(new URL(indirizzo, 'http://picus.test').searchParams.get('pagina'));
        const quanti = numero < 2 ? DIMENSIONE_MASSIMA : 5;
        return { elementi: Array.from({ length: quanti }, (_, i) => numero * 100 + i), pagina: numero, totale: 205 };
    });

    assert.equal(elementi.length, 205);
    assert.deepEqual(elementi.slice(98, 102), [98, 99, 100, 101]);
    assert.deepEqual(indirizzi, [0, 1, 2].map(numero =>
        `/api/utenze/rubrica?ruolo=OPT&pagina=${numero}&dimensione=100`));

    const esatte = [];
    await leggiTutteLePagine('/elenco', {}, async indirizzo => {
        esatte.push(indirizzo);
        return { elementi: Array.from({ length: 100 }, (_, i) => i), totale: 100 };
    });
    assert.equal(esatte.length, 1, 'una pagina piena che completa il totale non richiede la successiva');
});

test('leggiTutteLePagine segnala un elenco cambiato tra una pagina e l’altra invece di restituirlo come completo',
    async () => {
        const account = numero => ({ id: `account-${numero}`, nome: `Account ${numero}` });
        const da = (primo, quanti) => Array.from({ length: quanti }, (_, i) => account(primo + i));
        const pagine = (...risposte) => async indirizzo =>
            risposte[Number(new URL(indirizzo, 'http://picus.test').searchParams.get('pagina'))];

        await assert.rejects(leggiTutteLePagine('/api/utenze/rubrica', {}, pagine(
            { elementi: da(0, 100), totale: 102 },
            { elementi: da(99, 4), totale: 103 }
        )), ElencoIncompleto, 'un account aggiunto dopo la prima pagina cambia il totale e fa ripetere l’ultimo letto');

        await assert.rejects(leggiTutteLePagine('/api/utenze/rubrica', {}, pagine(
            { elementi: da(0, 100), totale: 102 },
            { elementi: da(99, 2), totale: 102 }
        )), ElencoIncompleto, 'con un account aggiunto e uno tolto il totale resta uguale ma la pagina si sovrappone');

        await assert.rejects(leggiTutteLePagine('/api/utenze/rubrica', {}, pagine(
            { elementi: da(0, 100), totale: 102 },
            { elementi: da(100, 1), totale: 101 }
        )), ElencoIncompleto, 'un account tolto dopo la prima pagina cambia il totale');

        await assert.rejects(leggiTutteLePagine('/elenco', {}, pagine({ elementi: [1, 2, 1], totale: 3 })),
            ElencoIncompleto, 'anche un valore semplice ripetuto è una sovrapposizione');
        await assert.rejects(leggiTutteLePagine('/elenco', {}, pagine({ elementi: [1, 2, 3], totale: 2 })),
            ElencoIncompleto, 'più elementi del totale non sono un elenco coerente');

        const completo = await leggiTutteLePagine('/api/utenze/rubrica', {}, pagine(
            { elementi: da(0, 100), totale: 102 },
            { elementi: da(100, 2), totale: 102 }
        ));
        assert.deepEqual(completo.map(voce => voce.id), da(0, 102).map(voce => voce.id));
    });

test('leggiTutteLePagine segnala un elenco letto solo in parte invece di restituirlo come completo', async () => {
    const pagina = (elementi, totale) => async () => ({ elementi, totale });
    const cento = Array.from({ length: DIMENSIONE_MASSIMA }, (_, i) => i);

    await assert.rejects(leggiTutteLePagine('/elenco', {}, pagina(undefined, 0)), ElencoIncompleto,
        'una risposta senza elementi non vale come elenco vuoto');
    await assert.rejects(leggiTutteLePagine('/elenco', {}, async () => [1, 2]), ElencoIncompleto);
    await assert.rejects(leggiTutteLePagine('/elenco', {}, pagina([1], undefined)), ElencoIncompleto,
        'senza totale non si sa se l’elenco è completo');
    await assert.rejects(leggiTutteLePagine('/elenco', {}, pagina([1], '1')), ElencoIncompleto);
    await assert.rejects(leggiTutteLePagine('/elenco', {}, pagina([1, 2], 3)), ElencoIncompleto,
        'una pagina corta prima del totale vuol dire che l’elenco è cambiato durante la lettura');

    let letture = 0;
    await assert.rejects(leggiTutteLePagine('/elenco', {}, async () => {
        letture++;
        return { elementi: cento.map(i => letture * 100 + i), totale: 20_001 };
    }), ElencoIncompleto, 'oltre il limite di pagine l’elenco resta incompleto');
    assert.equal(letture, 200);

    assert.deepEqual(await leggiTutteLePagine('/elenco', {}, pagina([], 0)), []);
    const errore = await leggiTutteLePagine('/elenco', {}, pagina([1], 2)).catch(causa => causa);
    assert.match(errore.message, /elenco completo/);
});
