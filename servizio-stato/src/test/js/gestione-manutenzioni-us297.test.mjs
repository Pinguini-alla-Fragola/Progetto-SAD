/**
 * #297 / #309 · Pagina di gestione del team per le manutenzioni (#435), task #309. Il modulo gestione.js viene
 * caricato in una nuova istanza per ogni prova, con documento, sessionStorage e fetch sostituiti: si avvia da solo,
 * legge lo stato.json sintetico e disegna le manutenzioni modificabili. Le verifiche riguardano ciò che la pagina invia
 * alle API di gestione (metodo, percorso, intestazione Authorization con la chiave del team, corpo con gli orari
 * italiani e il loro offset) e gli esiti che mostra: conferma, errore restituito dal backend, chiave rifiutata (401)
 * con il pannello di gestione nascosto e nessuna operazione ripetuta.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from '../../../../src/test/js/supporto/dom-finto.mjs';

const MODULO = new URL('../../main/resources/static/gestione/gestione.js', import.meta.url);
const SORGENTE = '../stato/stato.json';
const CHIAVE = 'chiave-sintetica-us297';

/** Nodo con il filtro :checked, che il DOM minimo condiviso non distingue. */
class Nodo extends NodoFinto {
    querySelectorAll(selettore) {
        const soloScelti = /:checked\s*$/.test(selettore);
        const trovati = super.querySelectorAll(soloScelti ? selettore.replace(/:checked\s*$/, '') : selettore);
        return soloScelti ? trovati.filter(nodo => nodo.checked) : trovati;
    }
}

function datiPubblici(manutenzioni = []) {
    return {
        riepilogo: 'OPERATIVO', ultimaRilevazione: '2026-12-10T20:04:30Z', validoFinoA: '2026-12-10T20:09:30Z',
        componenti: [
            { id: 'picus', nome: 'PICUS', stato: 'OPERATIVO' },
            { id: 'rendicontazione', nome: 'Rendicontazione', stato: 'OPERATIVO' },
            { id: 'oscuratore', nome: 'Oscuramento dati personali', stato: 'OPERATIVO' }
        ],
        incidenti: [], incidentiDisponibili: true, manutenzioni, manutenzioniDisponibili: true
    };
}

/** Manutenzione in corso come arriva dall'API: gli istanti hanno anche i secondi. */
const IN_CORSO = {
    id: 'man-us297-gestione', titolo: 'Migrazione (sintetico)', motivo: 'Cambio di server (sintetico)',
    componenti: ['rendicontazione', 'picus'], inizio: '2026-12-10T19:58:30Z', fine: '2026-12-10T21:00:00Z',
    fusoOrario: 'Europe/Rome', stato: 'IN_CORSO', aggiornamenti: []
};

/** Modulo con i campi nominati del markup reale e un contenitore data-componenti. */
function modulo(campi) {
    const form = new Nodo('form');
    form.elements = Object.fromEntries(campi.map(nome => [nome, new Nodo('input')]));
    const contenitore = new Nodo('div');
    contenitore.dataset.componenti = '';
    form.append(contenitore);
    form.reset = () => Object.values(form.elements).forEach(campo => { campo.value = ''; });
    return { form, contenitore };
}

/** Attende una condizione cedendo il turno al ciclo degli eventi; fallisce oltre il limite. */
async function attendi(descrizione, condizione, timeoutMs = 2_000) {
    const limite = Date.now() + timeoutMs;
    while (!condizione()) {
        if (Date.now() > limite) assert.fail(`Entro ${timeoutMs} ms non si è verificato: ${descrizione}`);
        await new Promise(fatto => setImmediate(fatto));
    }
}

/**
 * Carica una nuova istanza di gestione.js con la chiave già nella sessione. risposte decide l'esito di ogni chiamata
 * di gestione dal metodo e dal percorso; le letture di stato.json restituiscono sempre i dati indicati.
 */
async function apriGestione(t, { manutenzioni = [IN_CORSO], risposte = () => ({ status: 200, corpo: {} }) } = {}) {
    const nodi = new Map();
    const nodo = selettore => {
        if (!nodi.has(selettore)) nodi.set(selettore, new Nodo('div'));
        return nodi.get(selettore);
    };
    const pubblicazione = modulo(['titolo', 'motivo', 'inizio', 'fine']);
    const incidente = modulo(['titolo', 'impatto']);
    nodi.set('[data-manutenzione-modulo]', pubblicazione.form);
    nodi.set('[data-nuovo-incidente]', incidente.form);
    const documento = {
        body: { dataset: { sorgente: SORGENTE } },
        createElement: tag => new Nodo(tag), createElementNS: (_, tag) => new Nodo(tag),
        querySelector: nodo,
        querySelectorAll: selettore => selettore === '[data-componenti]'
            ? [incidente.contenitore, pubblicazione.contenitore] : []
    };
    const sessione = new Map([['picus-stato-chiave', CHIAVE]]);
    const chiamate = [];
    const letture = [];
    const sostituti = {
        document: documento,
        sessionStorage: {
            getItem: chiave => sessione.get(chiave) ?? null,
            setItem: (chiave, valore) => sessione.set(chiave, String(valore)),
            removeItem: chiave => sessione.delete(chiave)
        },
        fetch: async (url, opzioni = {}) => {
            if (url === SORGENTE) {
                letture.push(url);
                return Response.json(datiPubblici(manutenzioni));
            }
            const metodo = opzioni.method ?? 'GET';
            if (url === 'incidenti' && metodo === 'GET') return Response.json([]);
            chiamate.push({ url, metodo, autorizzazione: opzioni.headers?.Authorization,
                corpo: opzioni.body === undefined ? undefined : JSON.parse(opzioni.body) });
            const { status, corpo } = risposte(metodo, url);
            return corpo === undefined ? new Response(null, { status }) : Response.json(corpo, { status });
        }
    };
    const originali = Object.fromEntries(Object.keys(sostituti).map(n => [n, Object.getOwnPropertyDescriptor(globalThis, n)]));
    for (const [nome, valore] of Object.entries(sostituti)) {
        Object.defineProperty(globalThis, nome, { configurable: true, writable: true, value: valore });
    }
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });

    const istanza = new URL(MODULO);
    istanza.searchParams.set('us297', `${process.pid}-${Date.now()}-${Math.random()}`);
    const esportati = await import(istanza.href);
    const elenco = nodo('[data-manutenzioni]');
    await attendi('primo disegno delle manutenzioni', () => elenco.children.length > 0);
    return {
        esportati, chiamate, letture, sessione, elenco, pubblicazione,
        esito: nodo('[data-esito]'), gestione: nodo('[data-gestione]'), chiaveModulo: nodo('[data-chiave-modulo]')
    };
}

/** Seleziona i servizi indicati nel modulo, tra le caselle disegnate dalla pagina. */
function scegli(contenitore, ids) {
    for (const casella of contenitore.querySelectorAll('input')) casella.checked = ids.includes(casella.value);
}

/** Modulo di azione di una scheda, riconosciuto dal testo del suo comando. */
function azione(scheda, testoComando) {
    return scheda.querySelectorAll('form').find(form => form.querySelector('button')?.textContent === testoComando);
}

test('CA-01 · l\'ora italiana inserita diventa un istante con l\'offset del fuso Europe/Rome', async t => {
    const { esportati } = await apriGestione(t);
    const { istanteItaliano, localeItaliano } = esportati;

    assert.equal(istanteItaliano('2026-12-11T22:00'), '2026-12-11T22:00:00+01:00', 'in inverno +01:00');
    assert.equal(istanteItaliano('2027-07-01T22:00'), '2027-07-01T22:00:00+02:00', 'in estate +02:00');
    assert.equal(istanteItaliano('2027-03-28T02:30'), null, 'ora saltata dal passaggio all\'ora legale');
    assert.equal(istanteItaliano(''), null);
    assert.equal(istanteItaliano('11/12/2026 22:00'), null);
    assert.equal(localeItaliano('2026-12-11T21:00:00Z'), '2026-12-11T22:00', 'da istante a ora italiana');
    assert.equal(localeItaliano(istanteItaliano('2027-07-01T09:15')), '2027-07-01T09:15', 'andata e ritorno');
});

test('CA-01 · pubblicazione: POST con la chiave del team, servizi, motivo e finestra con offset; esito mostrato', async t => {
    const g = await apriGestione(t, {
        manutenzioni: [],
        risposte: (metodo, url) => metodo === 'POST' && url === 'manutenzioni'
            ? { status: 201, corpo: { ...IN_CORSO, stato: 'PROGRAMMATA' } } : { status: 500, corpo: {} }
    });
    const { form, contenitore } = g.pubblicazione;
    form.elements.titolo.value = '  Aggiornamento database (sintetico) ';
    form.elements.motivo.value = 'Nuova versione (sintetico)';
    form.elements.inizio.value = '2026-12-11T22:00';
    form.elements.fine.value = '2026-12-11T23:30';
    scegli(contenitore, ['picus', 'oscuratore']);
    const lettureIniziali = g.letture.length;

    await form.dispatch('submit');
    await attendi('esito della pubblicazione', () => !g.esito.hidden && g.esito.textContent !== '');

    assert.deepEqual(g.chiamate, [{
        url: 'manutenzioni', metodo: 'POST', autorizzazione: `Bearer ${CHIAVE}`,
        corpo: {
            titolo: 'Aggiornamento database (sintetico)', motivo: 'Nuova versione (sintetico)',
            componenti: ['picus', 'oscuratore'], inizio: '2026-12-11T22:00:00+01:00', fine: '2026-12-11T23:30:00+01:00'
        }
    }]);
    assert.equal(g.esito.textContent, 'Manutenzione pubblicata.');
    assert.equal(g.esito.dataset.tono, 'ok');
    await attendi('rilettura di stato.json', () => g.letture.length > lettureIniziali);
});

test('CA-01 · senza servizi scelti o con un\'ora inesistente la pagina non invia nulla', async t => {
    const g = await apriGestione(t, { manutenzioni: [] });
    const { form, contenitore } = g.pubblicazione;
    form.elements.titolo.value = 'Titolo (sintetico)';
    form.elements.motivo.value = 'Motivo (sintetico)';
    form.elements.inizio.value = '2026-12-11T22:00';
    form.elements.fine.value = '2026-12-11T23:00';

    scegli(contenitore, []);
    await form.dispatch('submit');
    assert.equal(g.esito.textContent, 'Seleziona almeno un servizio.');

    scegli(contenitore, ['picus']);
    form.elements.inizio.value = '2027-03-28T02:30';
    await form.dispatch('submit');
    assert.match(g.esito.textContent, /^Indica inizio e fine con data e ora\./);
    assert.deepEqual(g.chiamate, [], 'nessuna chiamata alle API di gestione');
});

test('CA-01 · la lista del team mostra finestra in ora italiana, servizi e motivo delle manutenzioni non concluse', async t => {
    const conclusa = { ...IN_CORSO, id: 'man-conclusa', titolo: 'Conclusa (sintetico)', stato: 'CONCLUSA' };
    const g = await apriGestione(t, { manutenzioni: [IN_CORSO, conclusa] });

    const schede = g.elenco.querySelectorAll('article');
    assert.equal(schede.length, 1, 'le concluse si consultano nella pagina pubblica');
    const [scheda] = schede;
    assert.equal(scheda.querySelector('h3').textContent, 'Migrazione (sintetico)');
    assert.equal(scheda.querySelector('.etichetta').textContent, 'In corso');
    const voci = Object.fromEntries(scheda.querySelectorAll('dl div').map(coppia =>
        [coppia.querySelector('dt').textContent, coppia.querySelector('dd').textContent]));
    assert.equal(voci['Finestra (ora italiana)'], '10 dic 2026, 20:58 – 10 dic 2026, 22:00');
    assert.equal(voci.Servizi, 'Rendicontazione, PICUS');
    assert.equal(voci.Motivo, 'Cambio di server (sintetico)');
});

test('CA-01 · modifica durante l\'intervento: PUT che allunga la fine e rimanda inizio e servizi originali', async t => {
    const g = await apriGestione(t, {
        risposte: (metodo, url) => metodo === 'PUT' && url === `manutenzioni/${IN_CORSO.id}`
            ? { status: 200, corpo: IN_CORSO } : { status: 500, corpo: {} }
    });
    const [scheda] = g.elenco.querySelectorAll('article');
    const modifica = scheda.querySelectorAll('button').find(b => b.textContent === 'Modifica la finestra');
    await modifica.dispatch('click');
    const { form } = g.pubblicazione;
    assert.equal(form.elements.inizio.value, '2026-12-10T20:58', 'campo in ora italiana');
    assert.equal(form.elements.fine.value, '2026-12-10T22:00');

    form.elements.fine.value = '2026-12-10T23:00';
    await form.dispatch('submit');
    await attendi('esito della modifica', () => g.esito.textContent !== '');

    assert.equal(g.chiamate.length, 1);
    const [chiamata] = g.chiamate;
    assert.equal(chiamata.metodo, 'PUT');
    assert.equal(chiamata.autorizzazione, `Bearer ${CHIAVE}`);
    assert.deepEqual(chiamata.corpo, {
        titolo: 'Migrazione (sintetico)', motivo: 'Cambio di server (sintetico)',
        componenti: ['rendicontazione', 'picus'], inizio: '2026-12-10T19:58:30Z', fine: '2026-12-10T23:00:00+01:00'
    }, 'inizio e servizi non toccati restano quelli registrati, così il backend accetta la sola modifica della fine');
    assert.equal(g.esito.textContent, 'Manutenzione modificata.');
});

test('CA-02 · chiusura dalla lista del team: POST su /chiusura, senza corpo se il messaggio finale è vuoto', async t => {
    const g = await apriGestione(t, {
        risposte: (metodo, url) => url === `manutenzioni/${IN_CORSO.id}/chiusura`
            ? { status: 200, corpo: { ...IN_CORSO, stato: 'CONCLUSA' } } : { status: 500, corpo: {} }
    });
    const [scheda] = g.elenco.querySelectorAll('article');
    const chiusura = azione(scheda, 'Chiudi la manutenzione');
    chiusura.querySelector('textarea').value = '   ';

    await chiusura.dispatch('submit');
    await attendi('esito della chiusura', () => g.esito.textContent !== '');

    assert.deepEqual(g.chiamate, [{
        url: `manutenzioni/${IN_CORSO.id}/chiusura`, metodo: 'POST', autorizzazione: `Bearer ${CHIAVE}`, corpo: undefined
    }]);
    assert.equal(g.esito.dataset.tono, 'ok');
});

test('CA-03 · chiave rifiutata (401): la pagina lo dice, dimentica la chiave e nasconde i comandi riservati', async t => {
    const g = await apriGestione(t, { risposte: () => ({ status: 401, corpo: undefined }) });
    const [scheda] = g.elenco.querySelectorAll('article');
    const aggiornamento = azione(scheda, 'Pubblica l’aggiornamento');
    aggiornamento.querySelector('textarea').value = 'Tentativo (sintetico)';
    const lettureIniziali = g.letture.length;

    await aggiornamento.dispatch('submit');
    await attendi('esito del diniego', () => g.esito.textContent !== '');

    assert.equal(g.chiamate.length, 1, 'una sola richiesta, nessun nuovo tentativo');
    assert.equal(g.esito.textContent, 'Chiave non valida o gestione disattivata. Inseriscila di nuovo.');
    assert.equal(g.esito.dataset.tono, 'attenzione');
    assert.equal(g.sessione.has('picus-stato-chiave'), false, 'la chiave rifiutata non resta nella sessione');
    assert.equal(g.gestione.hidden, true, 'pannello di gestione nascosto');
    assert.equal(g.chiaveModulo.hidden, false, 'si torna alla richiesta della chiave');
    assert.equal(g.letture.length, lettureIniziali, 'nessuna rilettura: per la pagina non è cambiato nulla');
});

test('CA-03 · errore del backend (409): la pagina mostra il suo messaggio e mantiene la chiave', async t => {
    const g = await apriGestione(t, {
        risposte: () => ({ status: 409, corpo: { errore: 'Durante la manutenzione si può cambiare solo la fine' } })
    });
    const [scheda] = g.elenco.querySelectorAll('article');
    const aggiornamento = azione(scheda, 'Pubblica l’aggiornamento');
    aggiornamento.querySelector('textarea').value = 'Nota (sintetico)';

    await aggiornamento.dispatch('submit');
    await attendi('esito dell\'errore', () => g.esito.textContent !== '');

    assert.equal(g.esito.textContent, 'Durante la manutenzione si può cambiare solo la fine');
    assert.equal(g.sessione.get('picus-stato-chiave'), CHIAVE);
    assert.equal(g.gestione.hidden, false);
});
