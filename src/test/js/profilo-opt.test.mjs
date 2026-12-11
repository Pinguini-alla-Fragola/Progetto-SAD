/**
 * Profilo dell'OPT: l'indirizzo della sede si sceglie dai suggerimenti (combobox con tastiera, ricerche superate
 * ignorate, via senza civico), poi sede e referente si salvano insieme con un solo PUT.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    SCEGLI_DALL_ELENCO, collegaProfiloOpt, collegaSceltaIndirizzo
} from '../../main/resources/static/js/profilo-opt.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';

const attendi = () => new Promise(setImmediate);
const CON_CIVICO = { indirizzo: 'Via Toledo 156', dettaglio: '80134 Napoli · Montecalvario', scelta: 'firma-156' };
const SENZA_CIVICO = { indirizzo: 'Via Toledo', dettaglio: '80134 Napoli', scelta: null };

function documento(t) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { activeElement: null, createElement: tag => new NodoFinto(tag), createTextNode: testo => String(testo) },
        configurable: true
    });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
}

/** Campo dell'indirizzo con il riquadro dei suggerimenti, e un orologio che decide quando scade la pausa. */
function combobox(t, { valore = '' } = {}) {
    documento(t);
    const contenitore = new NodoFinto('div', { classe: 'campo' });
    const campo = Object.assign(new NodoFinto('input'), { name: 'indirizzo', value: valore });
    const riquadro = new NodoFinto('div');
    riquadro.hidden = true;
    const elenco = new NodoFinto('ul', { id: 'profilo-indirizzi' });
    elenco.setAttribute('role', 'listbox');
    riquadro.append(elenco);
    contenitore.append(campo, riquadro);
    const pause = [];
    const orologio = {
        attendi: (fn) => { pause.push(fn); return pause.length; },
        annulla: () => { pause.length = 0; },
        /** Fa scadere la pausa in corso, se c'è, e lascia finire la ricerca. */
        scadi: async () => { const fn = pause.pop(); pause.length = 0; fn?.(); await attendi(); }
    };
    return { campo, riquadro, elenco, orologio };
}

const scrivi = (campo, testo) => { campo.value = testo; campo.dispatchEvent({ type: 'input' }); };
const tasto = (campo, key) => {
    let impedito = false;
    campo.dispatchEvent({ type: 'keydown', key, preventDefault: () => { impedito = true; } });
    return impedito;
};
const voci = elenco => elenco.children.map(voce => voce.textContent);

test('da tre caratteri, dopo la pausa, cerca il testo ripulito e mostra i suggerimenti come opzioni', async t => {
    const c = combobox(t);
    const cercati = [];
    collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: async testo => { cercati.push(testo); return [CON_CIVICO, SENZA_CIVICO]; }, ...c.orologio });

    scrivi(c.campo, 'vi');
    await c.orologio.scadi();
    assert.deepEqual(cercati, [], 'meno di tre caratteri: nessuna ricerca');
    assert.equal(c.riquadro.hidden, true);

    scrivi(c.campo, '  via tol ');
    await c.orologio.scadi();

    assert.deepEqual(cercati, ['via tol']);
    assert.equal(c.riquadro.hidden, false);
    assert.equal(c.campo.getAttribute('aria-expanded'), 'true');
    assert.deepEqual(voci(c.elenco), ['Via Toledo 15680134 Napoli · Montecalvario', 'Via Toledo80134 Napoli']);
    assert.deepEqual(c.elenco.children.map(v => [v.id, v.getAttribute('role')]),
        [['profilo-indirizzi-0', 'option'], ['profilo-indirizzi-1', 'option']]);
});

test('frecce e Invio scelgono un indirizzo con civico: il campo lo mostra e la scelta firmata è pronta', async t => {
    const c = combobox(t);
    const sede = collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: async () => [CON_CIVICO, SENZA_CIVICO], ...c.orologio });
    scrivi(c.campo, 'via toledo 1');
    await c.orologio.scadi();

    assert.equal(tasto(c.campo, 'ArrowDown'), true);
    assert.equal(c.campo.getAttribute('aria-activedescendant'), 'profilo-indirizzi-0');
    tasto(c.campo, 'ArrowUp');
    assert.equal(c.campo.getAttribute('aria-activedescendant'), 'profilo-indirizzi-1', 'dal primo si torna all’ultimo');
    tasto(c.campo, 'ArrowDown');
    assert.equal(tasto(c.campo, 'Enter'), true);

    assert.equal(c.campo.value, 'Via Toledo 156');
    assert.equal(sede.scelta(), 'firma-156');
    assert.equal(c.riquadro.hidden, true);
    assert.equal(c.campo.getAttribute('aria-expanded'), 'false');

    scrivi(c.campo, 'Via Toledo 15');
    assert.equal(sede.scelta(), null, 'scrivere di nuovo annulla la scelta');
});

test('una via senza civico completa il campo e chiede il numero, senza scelta', async t => {
    const c = combobox(t);
    const sede = collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: async () => [CON_CIVICO, SENZA_CIVICO], ...c.orologio });
    scrivi(c.campo, 'via tol');
    await c.orologio.scadi();

    c.elenco.children[1].dispatchEvent({ type: 'click' });

    assert.equal(c.campo.value, 'Via Toledo ');
    assert.equal(sede.scelta(), null);
    assert.deepEqual(voci(c.elenco), ['Aggiungi il numero civico e scegli di nuovo.']);
    assert.equal(document.activeElement, c.campo);
});

test('una risposta arrivata dopo una ricerca più recente non sostituisce i suoi suggerimenti', async t => {
    const c = combobox(t);
    const risposte = [];
    collegaSceltaIndirizzo(c.campo, c.riquadro, {
        cerca: testo => new Promise(risolvi => risposte.push({ testo, risolvi })), ...c.orologio
    });
    scrivi(c.campo, 'via tol');
    await c.orologio.scadi();
    scrivi(c.campo, 'via chiaia');
    await c.orologio.scadi();

    risposte[1].risolvi([{ indirizzo: 'Via Chiaia 1', dettaglio: '80121 Napoli', scelta: 'firma-1' }]);
    await attendi();
    risposte[0].risolvi([CON_CIVICO]);
    await attendi();

    assert.deepEqual(voci(c.elenco), ['Via Chiaia 180121 Napoli']);
});

test('ogni modifica del testo scarta subito le opzioni della ricerca precedente, anche durante la pausa', async t => {
    const c = combobox(t);
    const risposte = [];
    const sede = collegaSceltaIndirizzo(c.campo, c.riquadro, {
        cerca: testo => new Promise(risolvi => risposte.push({ testo, risolvi })), ...c.orologio
    });

    scrivi(c.campo, 'via toledo');
    await c.orologio.scadi();
    scrivi(c.campo, 'via roma');
    risposte[0].risolvi([CON_CIVICO]);
    await attendi();

    assert.equal(c.riquadro.hidden, true, 'la risposta di «via toledo» arriva nella pausa di «via roma»: non si mostra');
    assert.equal(tasto(c.campo, 'ArrowDown'), false);
    assert.equal(tasto(c.campo, 'Enter'), false);
    assert.equal(sede.scelta(), null);

    await c.orologio.scadi();
    risposte[1].risolvi([{ indirizzo: 'Via Roma 1', dettaglio: '80132 Napoli', scelta: 'firma-roma' }]);
    await attendi();
    assert.deepEqual(voci(c.elenco), ['Via Roma 180132 Napoli']);

    scrivi(c.campo, 'via roma 2');
    assert.deepEqual(voci(c.elenco), ['Ricerca degli indirizzi…'], 'al posto delle opzioni vecchie, la ricerca nuova');
    assert.equal(c.campo.hasAttribute('aria-activedescendant'), false);
    assert.equal(tasto(c.campo, 'ArrowDown'), false);
    assert.equal(tasto(c.campo, 'Enter'), false);
    assert.equal(sede.scelta(), null);
    assert.deepEqual(risposte.map(r => r.testo), ['via toledo', 'via roma'], 'la nuova ricerca parte solo dopo la pausa');
});

test('dopo Esc o l’uscita dal campo una risposta in ritardo lascia chiuso l’elenco, e la pausa non cerca più', async t => {
    const c = combobox(t);
    const risposte = [];
    collegaSceltaIndirizzo(c.campo, c.riquadro, {
        cerca: testo => new Promise(risolvi => risposte.push({ testo, risolvi })), ...c.orologio
    });

    scrivi(c.campo, 'via toledo');
    await c.orologio.scadi();
    assert.equal(tasto(c.campo, 'Escape'), false, 'a elenco chiuso Esc resta libero per la pagina');
    risposte[0].risolvi([CON_CIVICO]);
    await attendi();
    assert.equal(c.riquadro.hidden, true, 'dopo Esc');

    scrivi(c.campo, 'via chiaia');
    await c.orologio.scadi();
    c.campo.dispatchEvent({ type: 'blur' });
    risposte[1].risolvi([CON_CIVICO]);
    await attendi();
    assert.equal(c.riquadro.hidden, true, 'dopo l’uscita dal campo');
    assert.equal(c.campo.getAttribute('aria-expanded'), 'false');

    scrivi(c.campo, 'via roma');
    c.campo.dispatchEvent({ type: 'blur' });
    await c.orologio.scadi();
    assert.equal(risposte.length, 2, 'uscendo dal campo nella pausa, la ricerca non parte');
});

test('nessun risultato, servizio non disponibile, Esc e uscita dal campo', async t => {
    const c = combobox(t);
    let risposta = async () => [];
    collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: () => risposta(), ...c.orologio });

    scrivi(c.campo, 'via inesistente');
    await c.orologio.scadi();
    assert.deepEqual(voci(c.elenco), ['Nessun indirizzo trovato nel tuo comune: controlla la via.']);
    assert.equal(tasto(c.campo, 'Escape'), true);
    assert.equal(c.riquadro.hidden, true);

    risposta = async () => { throw new ErroreHttp(503, { messaggio: 'Non disponibile', campi: { indirizzo: 'Riprova tra poco' } }); };
    scrivi(c.campo, 'via toledo');
    await c.orologio.scadi();
    assert.deepEqual(voci(c.elenco), ['Riprova tra poco']);
    c.campo.dispatchEvent({ type: 'blur' });
    assert.equal(c.riquadro.hidden, true);
});

// iPhone: il tocco su un suggerimento toglie il focus al campo prima del click, anche con pointerdown annullato.

const premi = nodo => nodo.dispatchEvent({ type: 'pointerdown', preventDefault() {} });

test('su iPhone l’indirizzo toccato si sceglie anche se il campo perde il focus prima del click', async t => {
    const c = combobox(t);
    const sede = collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: async () => [CON_CIVICO, SENZA_CIVICO], ...c.orologio });
    scrivi(c.campo, 'via tol');
    await c.orologio.scadi();
    const [conCivico] = c.elenco.children;

    premi(conCivico);
    c.campo.dispatchEvent({ type: 'blur' });
    assert.equal(c.riquadro.hidden, false, 'l’elenco resta sotto il dito fino al click');

    conCivico.dispatchEvent({ type: 'click' });
    assert.deepEqual([c.campo.value, sede.scelta(), c.riquadro.hidden], ['Via Toledo 156', 'firma-156', true]);
});

test('scorrere i suggerimenti o uscirne con il mouse premuto non sceglie, e uscendo dal campo l’elenco si chiude', async t => {
    const c = combobox(t);
    const sede = collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: async () => [CON_CIVICO], ...c.orologio });
    for (const [testo, fine] of [['via tol', { type: 'pointercancel' }], ['via tole', { type: 'pointerleave', pointerType: 'mouse' }]]) {
        scrivi(c.campo, testo);
        await c.orologio.scadi();
        premi(c.elenco.children[0]);
        c.elenco.dispatchEvent(fine);
        c.campo.dispatchEvent({ type: 'blur' });
        assert.deepEqual([c.riquadro.hidden, sede.scelta(), c.campo.value], [true, null, testo], fine.type);
    }
});

test('se lo scorrimento annulla il tocco dopo che il campo ha perso il focus, i suggerimenti si chiudono', async t => {
    const c = combobox(t);
    const sede = collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: async () => [CON_CIVICO], ...c.orologio });
    for (const [testo, fine] of [['via tol', { type: 'pointercancel' }], ['via tole', { type: 'pointerleave', pointerType: 'mouse' }]]) {
        scrivi(c.campo, testo);
        await c.orologio.scadi();
        premi(c.elenco.children[0]);
        c.campo.dispatchEvent({ type: 'blur' });
        assert.equal(c.riquadro.hidden, false, `${fine.type}: finché il gesto è in corso si aspetta il click`);
        c.elenco.dispatchEvent(fine);
        assert.deepEqual([c.riquadro.hidden, sede.scelta(), c.campo.value], [true, null, testo], fine.type);
    }
});

test('se il campo riprende il focus durante il tocco, lo scorrimento non chiude i suggerimenti', async t => {
    const c = combobox(t);
    collegaSceltaIndirizzo(c.campo, c.riquadro, { cerca: async () => [CON_CIVICO], ...c.orologio });
    scrivi(c.campo, 'via tol');
    await c.orologio.scadi();
    premi(c.elenco.children[0]);
    c.campo.dispatchEvent({ type: 'blur' });
    c.campo.dispatchEvent({ type: 'focus' });
    c.elenco.dispatchEvent({ type: 'pointercancel' });
    assert.equal(c.riquadro.hidden, false);
});

/** Modulo del profilo come lo scrive il server, con la sede già salvata. */
function moduloProfilo(t, valori = {}) {
    const c = combobox(t, { valore: valori.indirizzo ?? 'Via Roma 1' });
    const modulo = new NodoFinto('form', { id: 'modulo-profilo-opt' });
    const campi = { indirizzo: c.campo };
    const etichette = [];
    for (const nome of ['nome', 'cognome', 'telefono']) {
        const etichetta = new NodoFinto('label', { classe: 'campo' });
        const input = Object.assign(new NodoFinto('input'), { name: nome, value: valori[nome] ?? '' });
        input.closest = selettore => (selettore === 'label' ? etichetta : null);
        etichetta.append(input);
        etichette.push(etichetta);
        campi[nome] = input;
    }
    c.riquadro.setAttribute('data-suggerimenti', '');
    const invio = new NodoFinto('button');
    invio.setAttribute('type', 'submit');
    const piede = new NodoFinto('div', { classe: 'form-submit' });
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    piede.append(invio, esito);
    modulo.append(c.campo.parentElement, ...etichette, piede);
    modulo.elements = { namedItem: nome => campi[nome] ?? null };
    const doc = { getElementById: id => (id === 'modulo-profilo-opt' ? modulo : null), querySelectorAll: () => [] };
    return { ...c, doc, modulo, campi, invio, esito };
}

test('salvataggio: senza nuova scelta la sede resta e il referente va nello stesso PUT', async t => {
    const p = moduloProfilo(t, { nome: ' Anna ', cognome: 'Russo', telefono: '081 555 0123' });
    const chiamate = [];
    collegaProfiloOpt(p.doc, {
        ...p.orologio,
        api: async (url, opzioni) => {
            chiamate.push([url, opzioni]);
            assert.equal(p.invio.disabled, true, 'niente doppio invio durante il salvataggio');
            return { sede: 'Via Roma 1', nome: 'Anna', cognome: 'Russo', telefono: '081 555 0123' };
        }
    });

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [['/api/opt/profilo', { method: 'PUT', body: { sede: null, nome: 'Anna', cognome: 'Russo',
        telefono: '081 555 0123' } }]]);
    assert.equal(p.campi.nome.value, 'Anna');
    assert.equal(p.esito.textContent, 'Profilo salvato.');
    assert.equal(p.invio.disabled, false);
});

test('un indirizzo scritto ma non scelto dall’elenco non parte: l’errore è sul campo', async t => {
    const p = moduloProfilo(t);
    const chiamate = [];
    collegaProfiloOpt(p.doc, { ...p.orologio, api: async (...args) => { chiamate.push(args); return []; } });
    scrivi(p.campo, 'Via Toledo 156');

    await p.modulo.dispatch('submit');

    assert.equal(chiamate.filter(([, opzioni]) => opzioni?.method === 'PUT').length, 0);
    assert.equal(p.campo.getAttribute('aria-invalid'), 'true');
    assert.deepEqual(p.campo.parentElement.querySelectorAll('.picus-errore').map(e => e.textContent), [SCEGLI_DALL_ELENCO]);
});

test('con la scelta dall’elenco il PUT porta la scelta firmata; gli errori del server vanno sui campi', async t => {
    const p = moduloProfilo(t);
    const corpi = [];
    collegaProfiloOpt(p.doc, {
        ...p.orologio,
        api: async (url, opzioni) => {
            if (url.startsWith('/api/opt/profilo/indirizzi')) {
                assert.equal(url, '/api/opt/profilo/indirizzi?testo=via%20toledo%201');
                return [CON_CIVICO];
            }
            corpi.push(opzioni.body);
            throw new ErroreHttp(400, { messaggio: 'Controlla i campi evidenziati',
                campi: { telefono: 'Usa solo cifre e spazi, con il + davanti se serve' } });
        }
    });
    scrivi(p.campo, 'via toledo 1');
    await p.orologio.scadi();
    p.elenco.children[0].dispatchEvent({ type: 'click' });

    await p.modulo.dispatch('submit');

    assert.equal(corpi[0].sede, 'firma-156');
    assert.equal(p.campi.telefono.getAttribute('aria-invalid'), 'true');
    assert.equal(p.esito.textContent, '');
});

test('durante il salvataggio i campi non si modificano; dopo un errore restano i dati e la scelta, per riprovare', async t => {
    const p = moduloProfilo(t, { nome: 'Anna', cognome: 'Russo', telefono: '081 555 0123' });
    const tutti = () => Object.values(p.campi);
    const corpi = [];
    let esito = async () => { throw new ErroreHttp(503, { messaggio: 'Servizio non disponibile' }); };
    collegaProfiloOpt(p.doc, {
        ...p.orologio,
        api: async (url, opzioni) => {
            if (url.startsWith('/api/opt/profilo/indirizzi')) return [CON_CIVICO];
            corpi.push(opzioni.body);
            assert.deepEqual(tutti().map(campo => campo.readOnly), tutti().map(() => true),
                'sede e referente bloccati finché il server non risponde');
            assert.equal(p.modulo.getAttribute('aria-busy'), 'true');
            assert.equal(p.riquadro.hidden, true, 'l’elenco dei suggerimenti si chiude');
            return esito();
        }
    });
    scrivi(p.campo, 'via toledo 1');
    await p.orologio.scadi();
    p.elenco.children[0].dispatchEvent({ type: 'click' });
    scrivi(p.campi.telefono, '081 555 9999');

    await p.modulo.dispatch('submit');

    assert.equal(p.esito.textContent, 'Servizio non disponibile');
    assert.deepEqual(tutti().map(campo => campo.readOnly), tutti().map(() => false));
    assert.equal(p.modulo.getAttribute('aria-busy'), 'false');
    assert.equal(p.campo.value, 'Via Toledo 156');
    assert.equal(p.campi.telefono.value, '081 555 9999');

    esito = async () => ({ sede: 'Via Toledo 156', nome: 'Anna', cognome: 'Russo', telefono: '081 555 9999' });
    await p.modulo.dispatch('submit');

    assert.deepEqual(corpi.map(corpo => [corpo.sede, corpo.telefono]),
        [['firma-156', '081 555 9999'], ['firma-156', '081 555 9999']], 'il secondo invio riusa la scelta firmata');
    assert.equal(p.esito.textContent, 'Profilo salvato.');
    assert.deepEqual(tutti().map(campo => campo.readOnly), tutti().map(() => false));
});

test('una sede o un referente cambiati altrove si rileggono da soli, ma non sopra quello che si sta scrivendo', async t => {
    const p = moduloProfilo(t, { nome: 'Anna', cognome: 'Russo', telefono: '081 555 0123' });
    const iscrizioni = [];
    const chiamate = [];
    let letto = { sede: 'Via Toledo 10', nome: 'Anna', cognome: 'Esposito', telefono: '081 555 0123' };
    collegaProfiloOpt(p.doc, {
        ...p.orologio,
        api: async (...argomenti) => { chiamate.push(argomenti); return letto; },
        segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
    });
    assert.deepEqual(iscrizioni.map(({ argomento }) => argomento), ['utenze']);
    const [{ aggiorna }] = iscrizioni;

    await aggiorna({ automatica: true, segnale: true });
    assert.deepEqual(chiamate.map(([url, { automatica, signal }]) => [url, automatica, signal instanceof AbortSignal]),
        [['/api/opt/profilo', true, true]], 'lettura automatica, annullabile da un salvataggio');
    assert.equal(p.campo.value, 'Via Toledo 10');
    assert.equal(p.campi.cognome.value, 'Esposito');

    p.campi.telefono.value = '081 000 0000';
    letto = { sede: 'Via Roma 1', nome: 'Bruno', cognome: 'Neri', telefono: '081 111 1111' };
    await aggiorna({ automatica: true, segnale: true });
    assert.equal(chiamate.length, 1, 'con un campo cambiato e non salvato non si rilegge');
    assert.equal(p.campi.telefono.value, '081 000 0000');
    assert.equal(p.campo.value, 'Via Toledo 10');
});

test('un segnale arrivato con il cursore nel profilo si recupera con una sola lettura quando il fuoco esce dal modulo',
    async t => {
        const p = moduloProfilo(t, { nome: 'Anna', cognome: 'Russo', telefono: '081 555 0123' });
        const chiamate = [];
        let aggiorna;
        collegaProfiloOpt(p.doc, {
            ...p.orologio,
            api: async (...argomenti) => {
                chiamate.push(argomenti);
                return { sede: 'Via Toledo 10', nome: 'Anna', cognome: 'Esposito', telefono: '081 555 0123' };
            },
            segui: (_, funzione) => { aggiorna = funzione; return () => {}; }
        });
        const esci = async verso => {
            p.doc.activeElement = verso;
            await p.modulo.dispatch('focusout', { relatedTarget: verso });
        };

        p.doc.activeElement = p.campi.telefono;
        await aggiorna({ automatica: true, segnale: true });
        assert.equal(chiamate.length, 0, 'con il cursore nel modulo non si rilegge');
        await esci(p.campi.nome);
        assert.equal(chiamate.length, 0, 'passare da un campo all’altro non è uscire dal modulo');

        await esci(null);
        assert.deepEqual(chiamate.map(([url, { automatica, signal }]) => [url, automatica, signal instanceof AbortSignal]),
            [['/api/opt/profilo', true, true]], 'lettura automatica, annullabile da un salvataggio');
        assert.equal(p.campo.value, 'Via Toledo 10');
        assert.equal(p.campi.cognome.value, 'Esposito');
    });

test('una lettura del profilo partita prima di un salvataggio e arrivata dopo non riporta il valore vecchio', async t => {
    const p = moduloProfilo(t, { nome: 'Anna', cognome: 'Russo', telefono: '081 555 0123' });
    const letture = [];
    let rispondiVecchia;
    let server = { sede: 'Via Roma 1', nome: 'Anna', cognome: 'Russo', telefono: '081 555 0123' };
    let aggiorna;
    collegaProfiloOpt(p.doc, {
        ...p.orologio,
        api: async (url, opzioni = {}) => {
            if (opzioni.method === 'PUT') {
                const { sede, ...referente } = opzioni.body;
                server = { ...server, ...referente, ...(sede ? { sede } : {}) };
                return server;
            }
            letture.push(opzioni);
            if (letture.length === 1) return new Promise(risolvi => { rispondiVecchia = risolvi; });
            return server;
        },
        segui: (_, funzione) => { aggiorna = funzione; return () => {}; }
    });

    const vecchia = aggiorna({ automatica: true, segnale: true });
    const lettaPrima = { ...server };
    p.campi.telefono.value = '081 555 9999';
    await p.modulo.dispatch('submit');
    rispondiVecchia(lettaPrima);
    await vecchia;
    await new Promise(setImmediate);

    assert.equal(p.campi.telefono.value, '081 555 9999', 'il valore salvato resta');
    assert.equal(letture.length, 2);
});
