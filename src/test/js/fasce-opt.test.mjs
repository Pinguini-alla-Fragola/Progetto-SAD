/**
 * Fasce di disponibilità lato OPT (#326): elenco e agenda della misura, modulo di aggiunta e modifica, errori locali
 * e del server, rimozione con conferma.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaFasceOpt } from '../../main/resources/static/js/fasce-opt.js';

const GIORNI = ['LUNEDI', 'MARTEDI', 'MERCOLEDI', 'GIOVEDI', 'VENERDI', 'SABATO', 'DOMENICA'];
const oggiARoma = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Rome' }).format(new Date());

const fascia = (id, campi = {}) => ({
    id, misuraId: 7, ricorrenza: 'SETTIMANALE', giorni: ['LUNEDI', 'MERCOLEDI'], oraInizio: '09:00', oraFine: '12:00',
    modalita: 'IN_PRESENZA', dal: '2026-12-07', al: null, ...campi
});
const occorrenza = (giorno, modalita = 'IN_PRESENZA') => ({
    fasciaId: 1, misuraId: 7, ricorrenza: 'SETTIMANALE', modalita,
    inizio: `${giorno}T09:00:00+01:00`, fine: `${giorno}T12:00:00+01:00`
});

function nodo(tag, dati = {}, attributi = {}) {
    const n = new NodoFinto(tag);
    Object.assign(n.dataset, dati);
    for (const [nome, valore] of Object.entries(attributi)) n.setAttribute(nome, valore);
    return n;
}

function controllo(tag, nome, valore = '', altro = {}) {
    const n = Object.assign(nodo(tag, {}, { name: nome }), { name: nome, value: valore }, altro);
    return n;
}

const spazioErrore = campo => nodo('span', {}, { 'data-errore-campo': campo });

/** Modello della pagina con le stesse parti del frammento fasce.html: il modulo lo clona a ogni apertura. */
function modelloFasce() {
    const parti = {
        esito: nodo('p', { fasceEsito: '' }),
        elencoTitolo: nodo('h3', { fasceElencoTitolo: '' }),
        elenco: nodo('ul', { fasceElenco: '' }),
        vuoto: nodo('p', { fasceVuoto: '' }),
        nuova: nodo('button', { fasceNuova: '' }),
        titoloForm: nodo('h3', { fasceFormTitolo: '' }),
        giorni: nodo('fieldset', { fasceGiorni: '' }),
        giornoMese: nodo('span', { fasceGiornoMese: '' }),
        salva: nodo('button', { fasceSalva: '' }),
        annulla: nodo('button', { fasceAnnulla: '' }),
        esitoForm: nodo('p', { fasceFormEsito: '' }),
        agenda: nodo('div', { fasceAgenda: '' })
    };
    const form = nodo('form', { fasceForm: '' });
    const campi = nodo('fieldset');
    campi.disabled = true;
    const elementi = {
        ricorrenza: controllo('input', 'ricorrenza', 'SETTIMANALE'),
        oraInizio: controllo('input', 'oraInizio'),
        oraFine: controllo('input', 'oraFine'),
        dal: controllo('input', 'dal'),
        al: controllo('input', 'al'),
        modalita: controllo('input', 'modalita', 'IN_PRESENZA')
    };
    const caselle = GIORNI.map(giorno => controllo('input', 'giorni', giorno, { checked: false }));
    parti.giorni.append(...caselle, spazioErrore('giorni'));
    campi.append(
        elementi.ricorrenza, spazioErrore('ricorrenza'), parti.giorni,
        elementi.oraInizio, spazioErrore('oraInizio'), elementi.oraFine, spazioErrore('oraFine'),
        elementi.dal, parti.giornoMese, spazioErrore('dal'), elementi.al, spazioErrore('al'),
        elementi.modalita, spazioErrore('modalita'), parti.salva, parti.annulla, parti.esitoForm
    );
    form.append(parti.titoloForm, campi);
    form.elements = elementi;
    // Come il reset del browser: ogni campo torna al valore scritto nella pagina.
    form.reset = () => {
        elementi.ricorrenza.value = 'SETTIMANALE';
        for (const nome of ['oraInizio', 'oraFine', 'dal', 'al']) elementi[nome].value = '';
        elementi.modalita.value = 'IN_PRESENZA';
        for (const casella of caselle) casella.checked = false;
    };
    const radice = nodo('div');
    radice.append(parti.esito, parti.elencoTitolo, parti.elenco, parti.vuoto, parti.nuova, form, parti.agenda);
    // Il modello è clonato una volta per apertura: qui il clone è lo stesso albero, che il test ispeziona.
    return { modello: { content: { cloneNode: () => radice } }, form, campi, caselle, ...parti, ...elementi };
}

/** Come nel browser, i valori scritti in dataset diventano testo. */
function nodoDiPagina(tag) {
    const n = new NodoFinto(tag);
    n.dataset = new Proxy({}, { set: (dati, chiave, valore) => { dati[chiave] = String(valore); return true; } });
    return n;
}

/** Pagina con server finto: {@code rispondi} riceve metodo, indirizzo e corpo e restituisce la risposta. */
function paginaFasce(t, rispondi) {
    const chiamate = [];
    const documento = {
        createElement: nodoDiPagina,
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        body: new NodoFinto('body'),
        activeElement: null
    };
    const originali = Object.fromEntries(['document', 'fetch'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true, writable: true,
        value: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return rispondi(metodo, url, corpo);
        }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    const pagina = modelloFasce();
    const contenitore = new NodoFinto('section');
    const apri = () => collegaFasceOpt(contenitore, pagina.modello, { optId: 'opt 1', misuraId: 7 });
    return { ...pagina, chiamate, documento, apri, contenitore };
}

/** Server con un elenco di fasce modificabile dai test e le occorrenze date. */
function serverFasce(fasce, occorrenze = []) {
    return (metodo, url) => {
        if (metodo === 'GET' && url.includes('/fasce?')) return Response.json(fasce);
        if (metodo === 'GET' && url.includes('/occorrenze?')) return Response.json(occorrenze);
        return new Response(null, { status: 204 });
    };
}

const righe = pagina => pagina.elenco.children;
const pulsanteRiga = (riga, testo) => riga.querySelectorAll('button').find(b => b.textContent === testo);
const testoEsito = esito => esito.textContent;

test('con fasce pubblicate l’OPT vede elenco e agenda, e il modulo si apre solo su richiesta', async t => {
    const pagina = paginaFasce(t, serverFasce([fascia(5)], [occorrenza('2026-12-07'), occorrenza('2026-12-09')]));
    await pagina.apri();

    assert.deepEqual(pagina.chiamate.map(({ url }) => url), [
        '/api/catalogo/offerte-opt/opt%201/fasce?misuraId=7',
        '/api/catalogo/offerte-opt/opt%201/occorrenze?misuraId=7'
    ]);
    assert.equal(righe(pagina).length, 1);
    assert.equal(righe(pagina)[0].dataset.fascia, '5');
    assert.match(righe(pagina)[0].textContent, /Ogni lunedì e mercoledì.*09:00–12:00 · In presenza.*dal 7 dicembre 2026/);
    assert.equal(pulsanteRiga(righe(pagina)[0], 'Rimuovi').getAttribute('aria-label'),
        'Rimuovi la fascia: Ogni lunedì e mercoledì, 09:00–12:00');
    assert.equal(pagina.vuoto.hidden, true);
    assert.equal(pagina.form.hidden, true, 'con fasce il modulo resta chiuso');
    assert.equal(pagina.nuova.hidden, false);
    assert.equal(pagina.campi.disabled, false, 'i campi si attivano dopo il caricamento');
    assert.equal(pagina.elenco.getAttribute('aria-busy'), 'false');
    const voci = pagina.agenda.querySelectorAll('li');
    assert.equal(voci.length, 2);
    assert.doesNotMatch(pagina.agenda.textContent, /In presenza/, 'con una sola modalità non la ripete per ogni voce');
});

test('senza fasce il modulo resta aperto, settimanale, con la data di oggi a Roma', async t => {
    const pagina = paginaFasce(t, serverFasce([]));
    await pagina.apri();

    assert.equal(pagina.vuoto.hidden, false);
    assert.equal(pagina.form.hidden, false);
    assert.equal(pagina.nuova.hidden, true);
    assert.equal(pagina.annulla.hidden, true, 'senza fasce non c’è nulla da annullare');
    assert.equal(pagina.dal.value, oggiARoma());
    assert.equal(pagina.titoloForm.textContent, 'Aggiungi una fascia');
    assert.equal(pagina.salva.textContent, 'Aggiungi fascia');
    assert.equal(pagina.giorni.hidden, false);
    assert.equal(pagina.giornoMese.hidden, true);
    assert.equal(pagina.agenda.textContent, 'Nessuna fascia nelle prossime quattro settimane.');
});

test('la cadenza mostra i giorni della settimana o il giorno del mese', async t => {
    const pagina = paginaFasce(t, serverFasce([]));
    await pagina.apri();

    pagina.ricorrenza.value = 'MENSILE';
    await pagina.form.dispatch('change', { target: pagina.ricorrenza });
    assert.equal(pagina.giorni.hidden, true);
    assert.ok(pagina.caselle.every(casella => casella.disabled));
    assert.equal(pagina.giornoMese.hidden, false);

    pagina.ricorrenza.value = 'GIORNALIERA';
    await pagina.form.dispatch('change', { target: pagina.ricorrenza });
    assert.equal(pagina.giornoMese.hidden, true);

    // Un cambio su un altro campo non tocca la cadenza.
    pagina.ricorrenza.value = 'SETTIMANALE';
    await pagina.form.dispatch('change', { target: pagina.oraInizio });
    assert.equal(pagina.giorni.hidden, true);
});

test('gli errori evidenti si segnalano accanto ai campi senza chiamare il server', async t => {
    const pagina = paginaFasce(t, serverFasce([]));
    await pagina.apri();
    pagina.dal.value = '';

    await pagina.form.dispatch('submit');

    const errore = campo => pagina.form.querySelector(`[data-errore-campo="${campo}"]`).textContent;
    assert.equal(errore('giorni'), 'Scegli almeno un giorno della settimana');
    assert.equal(errore('oraInizio'), "Indica l'orario di inizio");
    assert.equal(errore('oraFine'), "Indica l'orario di fine");
    assert.equal(errore('dal'), 'Indica il primo giorno di validità');
    assert.equal(pagina.oraInizio.getAttribute('aria-invalid'), 'true');
    assert.ok(pagina.caselle.every(casella => casella.getAttribute('aria-invalid') === 'true'));
    assert.equal(testoEsito(pagina.esitoForm), 'Controlla i campi della fascia');
    assert.ok(pagina.esitoForm.classList.contains('picus-errore'));
    assert.equal(pagina.documento.activeElement, pagina.caselle[0], 'il focus va al primo campo da correggere');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo !== 'GET').length, 0);

    // Correggendo, gli errori precedenti spariscono prima del nuovo controllo.
    pagina.caselle[0].checked = true;
    Object.assign(pagina.oraInizio, { value: '10:00' });
    Object.assign(pagina.oraFine, { value: '09:00' });
    pagina.dal.value = '2026-12-07';
    await pagina.form.dispatch('submit');
    assert.equal(errore('giorni'), '');
    assert.equal(pagina.caselle[0].getAttribute('aria-invalid'), null);
    assert.equal(errore('oraFine'), 'Indica un orario di fine successivo a quello di inizio');
});

test('aggiungere una fascia invia i sette campi e ricarica elenco e agenda', async t => {
    const fasce = [];
    const pagina = paginaFasce(t, (metodo, url, corpo) => {
        if (metodo === 'POST') {
            fasce.push(fascia(9, corpo));
            return Response.json(fasce.at(-1), { status: 201 });
        }
        return serverFasce(fasce, [occorrenza('2026-12-07')])(metodo, url);
    });
    await pagina.apri();
    pagina.ricorrenza.value = 'GIORNALIERA';
    pagina.caselle[0].checked = true;
    pagina.oraInizio.value = '09:00';
    pagina.oraFine.value = '12:00';
    pagina.dal.value = '2026-12-07';

    await pagina.form.dispatch('submit');

    const invio = pagina.chiamate.find(({ metodo }) => metodo === 'POST');
    assert.equal(invio.url, '/api/catalogo/offerte-opt/misure/7/fasce');
    assert.deepEqual(invio.corpo, {
        ricorrenza: 'GIORNALIERA', giorni: [], oraInizio: '09:00', oraFine: '12:00', modalita: 'IN_PRESENZA',
        dal: '2026-12-07', al: null
    }, 'una cadenza non settimanale non invia giorni e la fine assente vale null');
    assert.equal(righe(pagina).length, 1);
    assert.equal(testoEsito(pagina.esito), 'Fascia aggiunta.');
    assert.equal(pagina.form.hidden, true, 'con una fascia pubblicata il modulo si richiude');
    assert.equal(pagina.nuova.hidden, false);
    assert.equal(pagina.documento.activeElement, pagina.elencoTitolo);
    assert.equal(pagina.salva.disabled, false);
});

test('modificare una fascia precompila il modulo, la segna nell’elenco e invia un PUT', async t => {
    const fasce = [fascia(5, { al: '2027-03-31' })];
    const pagina = paginaFasce(t, (metodo, url, corpo) => {
        if (metodo === 'PUT') {
            fasce[0] = fascia(5, corpo);
            return Response.json(fasce[0]);
        }
        return serverFasce(fasce)(metodo, url);
    });
    await pagina.apri();

    await pulsanteRiga(righe(pagina)[0], 'Modifica').dispatch('click');

    assert.equal(pagina.form.hidden, false);
    assert.equal(pagina.nuova.hidden, true);
    assert.equal(pagina.annulla.hidden, false);
    assert.equal(pagina.titoloForm.textContent, 'Modifica: Ogni lunedì e mercoledì, 09:00–12:00');
    assert.equal(pagina.salva.textContent, 'Salva modifiche');
    assert.equal(pagina.documento.activeElement, pagina.titoloForm);
    assert.deepEqual(pagina.caselle.filter(c => c.checked).map(c => c.value), ['LUNEDI', 'MERCOLEDI']);
    assert.equal(pagina.al.value, '2027-03-31');
    assert.equal(righe(pagina)[0].getAttribute('aria-current'), 'true');

    pagina.oraFine.value = '13:00';
    await pagina.form.dispatch('submit');

    const modifica = pagina.chiamate.find(({ metodo }) => metodo === 'PUT');
    assert.equal(modifica.url, '/api/catalogo/offerte-opt/misure/7/fasce/5');
    assert.equal(modifica.corpo.oraFine, '13:00');
    assert.deepEqual(modifica.corpo.giorni, ['LUNEDI', 'MERCOLEDI']);
    assert.equal(testoEsito(pagina.esito), 'Fascia aggiornata.');
    assert.equal(pagina.form.hidden, true);
    assert.equal(righe(pagina)[0].getAttribute('aria-current'), null);
});

test('Annulla chiude il modulo e riporta il focus su «Aggiungi una fascia»', async t => {
    const pagina = paginaFasce(t, serverFasce([fascia(5)]));
    await pagina.apri();

    await pagina.nuova.dispatch('click');
    assert.equal(pagina.form.hidden, false);
    assert.equal(pagina.titoloForm.textContent, 'Aggiungi una fascia');
    assert.equal(pagina.dal.value, oggiARoma());

    await pagina.annulla.dispatch('click');
    assert.equal(pagina.form.hidden, true);
    assert.equal(pagina.nuova.hidden, false);
    assert.equal(pagina.documento.activeElement, pagina.nuova);
});

test('gli errori del server vanno accanto ai campi; quelli senza campo e i conflitti nell’esito del modulo', async t => {
    const risposte = [
        Response.json({ codice: 'BAD_REQUEST', messaggio: 'Formato dei dati non valido',
            campi: { oraInizio: 'Indica un orario HH:mm', fascia: 'Campo non previsto' } }, { status: 400 }),
        Response.json({ codice: 'CONFLICT', messaggio: 'Hai già 20 fasce per questa misura', campi: {} }, { status: 409 }),
        Response.json({ codice: 'UNAUTHORIZED', messaggio: 'Accesso richiesto' }, { status: 401 })
    ];
    const pagina = paginaFasce(t, (metodo, url) => metodo === 'POST' ? risposte.shift() : serverFasce([])(metodo, url));
    await pagina.apri();
    pagina.caselle[2].checked = true;
    pagina.oraInizio.value = '09:00';
    pagina.oraFine.value = '12:00';

    await pagina.form.dispatch('submit');
    assert.equal(pagina.form.querySelector('[data-errore-campo="oraInizio"]').textContent, 'Indica un orario HH:mm');
    assert.equal(testoEsito(pagina.esitoForm), 'Campo non previsto', 'il campo che il modulo non ha va nell’esito');
    assert.equal(pagina.documento.activeElement, pagina.oraInizio);
    assert.equal(pagina.salva.disabled, false);

    await pagina.form.dispatch('submit');
    assert.equal(testoEsito(pagina.esitoForm), 'Hai già 20 fasce per questa misura', 'il testo del server spiega il conflitto');
    assert.equal(pagina.documento.activeElement, pagina.esitoForm);

    await pagina.form.dispatch('submit');
    assert.match(testoEsito(pagina.esitoForm), /Accesso richiesto.*Accedi di nuovo/);
});

test('rimuovere chiede conferma: annullando non chiama il server, confermando ricarica e chiude la modifica', async t => {
    const fasce = [fascia(5), fascia(6, { giorni: ['VENERDI'] })];
    const pagina = paginaFasce(t, (metodo, url) => {
        if (metodo === 'DELETE') {
            fasce.splice(fasce.findIndex(f => url.endsWith('/' + f.id)), 1);
            return new Response(null, { status: 204 });
        }
        return serverFasce(fasce)(metodo, url);
    });
    await pagina.apri();
    const rispondiDialog = async (pulsante, valore) => {
        const clic = pulsante.dispatch('click');
        await new Promise(setImmediate);
        const dialog = pagina.documento._dialog;
        assert.equal(dialog.querySelector('.confirmation-request').textContent, 'Ogni lunedì e mercoledì, 09:00–12:00');
        dialog.returnValue = valore;
        await dialog.dispatch('close');
        await clic;
    };

    const rimuovi = pulsanteRiga(righe(pagina)[0], 'Rimuovi');
    await rispondiDialog(rimuovi, 'annulla');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'DELETE').length, 0);
    assert.equal(pagina.documento.activeElement, rimuovi, 'annullando il focus torna al pulsante');

    // La fascia in modifica viene rimossa: il modulo si richiude invece di restare su una fascia che non c’è più.
    await pulsanteRiga(righe(pagina)[0], 'Modifica').dispatch('click');
    await rispondiDialog(pulsanteRiga(righe(pagina)[0], 'Rimuovi'), 'conferma');

    const rimozione = pagina.chiamate.find(({ metodo }) => metodo === 'DELETE');
    assert.equal(rimozione.url, '/api/catalogo/offerte-opt/misure/7/fasce/5');
    assert.equal(righe(pagina).length, 1);
    assert.equal(testoEsito(pagina.esito), 'Fascia rimossa.');
    assert.equal(pagina.form.hidden, true);
    assert.equal(pagina.titoloForm.textContent, 'Aggiungi una fascia');
    assert.equal(pagina.documento.activeElement, pagina.elencoTitolo);
});

test('una rimozione non riuscita lo dice e lascia l’elenco com’era', async t => {
    const pagina = paginaFasce(t, (metodo, url) => metodo === 'DELETE'
        ? Response.json({ codice: 'NOT_FOUND', messaggio: 'Fascia non trovata' }, { status: 404 })
        : serverFasce([fascia(5)])(metodo, url));
    await pagina.apri();

    const clic = pulsanteRiga(righe(pagina)[0], 'Rimuovi').dispatch('click');
    await new Promise(setImmediate);
    pagina.documento._dialog.returnValue = 'conferma';
    await pagina.documento._dialog.dispatch('close');
    await clic;

    assert.equal(testoEsito(pagina.esito), 'Fascia non trovata');
    assert.ok(pagina.esito.classList.contains('picus-errore'));
    assert.equal(righe(pagina).length, 1);
});

test('un caricamento non riuscito si mostra nell’esito e lascia i campi disattivati', async t => {
    const pagina = paginaFasce(t, () => Response.json({ codice: 'UNAUTHORIZED', messaggio: 'Accesso richiesto' }, { status: 401 }));
    await pagina.apri();

    assert.match(testoEsito(pagina.esito), /Accesso richiesto.*Accedi di nuovo/);
    assert.equal(pagina.campi.disabled, true);
    assert.equal(pagina.elenco.getAttribute('aria-busy'), 'false');
});

test('l’agenda mostra le prime dodici occorrenze e la modalità solo quando cambia', async t => {
    const giorni = Array.from({ length: 14 }, (_, i) => `2026-12-${String(i + 7).padStart(2, '0')}`);
    const occorrenze = giorni.map((giorno, i) => occorrenza(giorno, i === 13 ? 'A_DISTANZA' : 'IN_PRESENZA'));
    const pagina = paginaFasce(t, serverFasce([fascia(5)], occorrenze));
    await pagina.apri();

    const voci = pagina.agenda.querySelectorAll('li');
    assert.equal(voci.length, 14);
    assert.equal(voci.filter(voce => !voce.hidden).length, 12);
    assert.match(pagina.agenda.textContent, /Mostra tutte \(14\)/);
    assert.match(voci[0].textContent, /In presenza/, 'con modalità diverse ogni voce la indica');
});
