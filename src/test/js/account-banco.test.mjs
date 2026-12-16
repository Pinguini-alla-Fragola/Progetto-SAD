/*
 * Elenco Account del Banco: righe compatte con pallino e stato, filtri a pillole con i conteggi di tutti gli account e
 * dettaglio nel pannello laterale, dove stanno le azioni. Le pagine arrivano dall'API in JSON, la prima all'avvio. Revoche, rinvii ed esiti restano coerenti anche quando una
 * rilettura sostituisce le righe o arriva in ritardo. Il pannello è quello vero, su un DOM minimo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';
import { creaElemento, pannelloDi, pillola } from './supporto/pannello-finto.mjs';
import { collegaElencoAccountBanco, comuneRiga, comuniAccount, riquadroStato } from '../../main/resources/static/js/account-banco.js';

const ORA = new Date('2026-12-08T10:00:00Z');
const OPT_DA_ATTIVARE = {
    id: 'opt-1', nome: 'OPT Alfa', email: 'alfa@picus.test', comune: 'Napoli', riferimento: 'OPT-01', ruolo: 'OPT',
    stato: 'IN_ATTESA_DI_ATTIVAZIONE', referente: 'Anna Bianchi', referenteTelefono: '081 555 0101',
    creatoIl: '2026-12-01T08:30:00Z', creatoDa: 'Banco Napoli',
    invitoInviatoIl: '2026-12-05T08:12:00Z', invitoScadenza: '2026-12-12T08:12:00Z'
};
const OPERATORE_ATTIVO = {
    id: 'op-1', nome: 'Mario Rossi', email: 'mario@picus.test', comune: 'Caserta', riferimento: 'INTERNO_BANCO',
    ruolo: 'OPERATORE', stato: 'ATTIVO', creatoIl: '2026-11-03T10:00:00Z'
};
const OPT_REVOCATA = {
    id: 'opt-2', nome: 'OPT Beta', email: 'beta@picus.test', comune: 'Aversa', riferimento: 'OPT-02', ruolo: 'OPT',
    stato: 'REVOCATO', conservatoFino: '2031-11-30T23:00:00Z', profiloConservato: true
};
const CONTEGGI = { ATTIVO: 7, IN_ATTESA_DI_ATTIVAZIONE: 2, REVOCATO: 1 };

/** Le azioni che il dettaglio può offrire, nell'ordine in cui le elenca {@link azioni}. */
const MODIFICA = 'Modifica';
const REVOCA = 'Revoca';
const RINVIA = 'Rinvia il link di attivazione';
const RIATTIVA = 'Riattiva l’accesso';
const AZIONI = [MODIFICA, REVOCA, RINVIA, RIATTIVA];

/** Un nodo è nel documento se ogni antenato lo tiene ancora tra i figli, fino al body. */
function collegato(nodo, body) {
    let attuale = nodo;
    while (attuale.parentElement) {
        if (!attuale.parentElement.children.includes(attuale)) return false;
        attuale = attuale.parentElement;
    }
    return attuale === body;
}

/**
 * Aggiunge ai nodi finti, per la durata del test, le proprietà che il DOM minimo non ha: isConnected (vale anche
 * per il dialog, che ne eredita il prototipo) ed elements dei moduli.
 */
function completaNodi(t, body) {
    const proprieta = {
        isConnected: { get() { return collegato(this, body); } },
        elements: { get() { return { namedItem: nome => this.discendenti().find(nodo => nodo.name === nome) ?? null }; } }
    };
    for (const [nome, descrittore] of Object.entries(proprieta)) {
        Object.defineProperty(NodoFinto.prototype, nome, { configurable: true, ...descrittore });
        t.after(() => delete NodoFinto.prototype[nome]);
    }
}

/** Pagina dell'elenco come la restituisce {@code GET /api/utenze/account}. */
const pagina = (righe, perStato = CONTEGGI) => ({ elementi: righe, pagina: 0, dimensione: 20, totale: righe.length, perStato });

async function prepara(t, { righe = [OPT_DA_ATTIVARE], conteggi = CONTEGGI, risposte = {}, conferma = () => true } = {}) {
    const body = new NodoFinto('body');
    completaNodi(t, body);
    const documento = sostituisciGlobale(t, 'document', {
        body,
        activeElement: body,
        createElement: creaElemento,
        createElementNS: (_, tag) => new NodoFinto(tag),
        getElementById: id => body.discendenti().find(nodo => nodo.id === id) ?? null,
        querySelector: selettore => body.querySelector(selettore)
    });

    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        chiamate.push({ url, metodo: opzioni.method, corpo: opzioni.body });
        const risposta = risposte[url];
        if (!risposta) throw new Error('URL imprevisto: ' + url);
        return typeof risposta === 'function' ? risposta() : risposta.clone();
    });

    const scheda = new NodoFinto('section');
    scheda.setAttribute('role', 'tabpanel');
    const titolo = new NodoFinto('h2', { id: 'account-titolo' });
    const utenti = new NodoFinto('div', { id: 'account' });
    scheda.append(titolo, utenti);
    body.append(scheda);

    const letture = [];
    let prossimaPagina = () => pagina(righe, conteggi);
    const conferme = [];
    const iscrizioni = [];
    const aggiorna = collegaElencoAccountBanco(utenti, {
        conferma: async dati => { conferme.push(dati); return conferma(dati); },
        // Ogni lettura porta oggetti nuovi, come una risposta del server.
        leggiAccount: async parametri => { letture.push(String(parametri)); return structuredClone(await prossimaPagina()); },
        aggiornaOfferte: async () => {},
        adesso: () => ORA,
        segui: (argomento, aggiorna, { primaLettura }) => {
            iscrizioni.push({ argomento, aggiorna });
            void primaLettura();
            return () => {};
        }
    });

    const ui = {
        documento, utenti, titolo, chiamate, letture, conferme, aggiorna, iscrizioni,
        servi: funzione => { prossimaPagina = funzione; },
        righe: () => utenti.querySelectorAll('.riga-compatta'),
        riga: id => ui.righe().find(riga => riga.dataset.id === id),
        apriRiga: id => ui.riga(id).querySelector('button').dispatch('click'),
        pannello: () => pannelloDi(scheda),
        pulsante: testo => ui.pannello().querySelectorAll('button').find(nodo => nodo.textContent.trim() === testo) ?? null,
        /** Le azioni presenti nel dettaglio aperto, tra quelle di {@link AZIONI}. */
        azioni: () => AZIONI.filter(testo => ui.pulsante(testo)),
        esito: () => ui.pannello().querySelector('.account-esito'),
        pillola: testo => pillola(utenti, testo)
    };
    await attendiGiri();
    return ui;
}

/** Quello che una riga compatta mostra: nome, email, ruolo e comune, stato e colore del pallino. */
const descriviRiga = riga => ({
    nome: riga.querySelector('strong').textContent,
    sotto: riga.querySelector('.riga-sotto').textContent,
    fase: riga.querySelector('.riga-fase').textContent,
    quando: riga.querySelector('.riga-quando').textContent,
    punto: riga.querySelector('.riga-punto').dataset.punto
});

const riuscita = corpo => Response.json(corpo);
const rifiutata = (stato, corpo) => Response.json(corpo, { status: stato });

test('la prima pagina si legge dall’API all’avvio e diventa righe compatte con stato, ruolo e comune', async t => {
    const ui = await prepara(t, { righe: [OPT_DA_ATTIVARE, OPERATORE_ATTIVO, OPT_REVOCATA] });

    assert.deepEqual(ui.righe().map(descriviRiga), [
        { nome: 'OPT Alfa', sotto: 'alfa@picus.test', fase: 'OPT · Napoli', quando: 'Da attivare', punto: 'attesa' },
        { nome: 'Mario Rossi', sotto: 'mario@picus.test', fase: 'Operatore interno · Caserta', quando: 'Attivo', punto: 'ok' },
        { nome: 'OPT Beta', sotto: 'beta@picus.test', fase: 'OPT · Aversa', quando: 'Revocato', punto: 'spento' }
    ]);
    assert.deepEqual({ ...ui.riga('op-1').dataset }, { id: 'op-1', stato: 'ATTIVO' }, 'la riga non porta i dati dell’account');
    assert.equal(ui.letture.length, 1, 'una sola lettura all’avvio');
});

test('un segnale delle utenze rilegge l’elenco da solo: account nuovi e stati cambiati compaiono senza ricaricare', async t => {
    const ui = await prepara(t, { righe: [OPT_DA_ATTIVARE] });
    assert.deepEqual(ui.iscrizioni.map(({ argomento }) => argomento), ['utenze']);

    ui.servi(() => pagina([{ ...OPT_DA_ATTIVARE, stato: 'ATTIVO' }, OPERATORE_ATTIVO]));
    await ui.iscrizioni[0].aggiorna({ automatica: true, segnale: true });
    await attendiGiri();

    assert.equal(ui.letture.length, 2);
    assert.deepEqual(ui.righe().map(riga => riga.dataset.id), ['opt-1', 'op-1']);
    assert.equal(ui.riga('opt-1').dataset.stato, 'ATTIVO');
});

test('le pillole dello stato mostrano i conteggi di tutti gli account e chiedono al server la pagina filtrata', async t => {
    const ui = await prepara(t);
    assert.deepEqual(ui.utenti.querySelectorAll('.list-pill').map(nodo => nodo.textContent),
        ['Tutti10', 'Attivi7', 'Da attivare2', 'Revocati1']);

    ui.servi(() => pagina([OPT_REVOCATA], { ATTIVO: 7, IN_ATTESA_DI_ATTIVAZIONE: 1, REVOCATO: 2 }));
    await ui.pillola('Revocati').dispatch('click');
    await attendiGiri();

    assert.equal(new URLSearchParams(ui.letture.at(-1)).get('stato'), 'REVOCATO', 'la pagina si chiede filtrata al server');
    assert.equal(ui.pillola('Revocati').getAttribute('aria-pressed'), 'true');
    assert.deepEqual(ui.righe().map(riga => riga.dataset.id), ['opt-2']);
    assert.deepEqual(ui.utenti.querySelectorAll('.list-pill').map(nodo => nodo.textContent),
        ['Tutti10', 'Attivi7', 'Da attivare1', 'Revocati2'], 'i conteggi sono quelli dell’ultima pagina letta');
});

test('il dettaglio di una OPT da attivare: fatti, link inviato e scadenza, referente, chi l’ha creata e le azioni', async t => {
    const ui = await prepara(t);
    await ui.apriRiga('opt-1');

    const pannello = ui.pannello();
    assert.equal(pannello.open, true);
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'OPT Alfa');
    assert.equal(ui.documento.activeElement, pannello.querySelector('.pannello-titolo'), 'il fuoco va al titolo del dettaglio');
    assert.equal(ui.riga('opt-1').querySelector('button').getAttribute('aria-current'), 'true', 'la riga aperta è segnata');
    assert.deepEqual(pannello.querySelectorAll('.pannello-fatti li').map(voce => voce.textContent),
        ['OPT · codice struttura OPT-01', 'Napoli', 'alfa@picus.test']);
    assert.equal(pannello.querySelector('.pannello-esito').textContent,
        'Account da attivareLink inviato il 5 dic alle 9:12. Scade il 12 dic.');
    const dati = Object.fromEntries(pannello.querySelectorAll('.pannello-dati div')
        .map(coppia => [coppia.querySelector('dt').textContent, coppia.querySelector('dd').textContent]));
    assert.deepEqual(dati, {
        Referente: 'Anna Bianchi', 'Telefono del referente': '081 555 0101', 'Creato da': 'Banco Napoli',
        'Creato il': '1 dic 2026'
    });
    assert.deepEqual(ui.azioni(), [MODIFICA, REVOCA, RINVIA], 'l’email di accesso si cambia da qui; niente riattivazione');
    assert.ok(pannello.querySelector('button[data-apri-modifica-anagrafica]'), 'denominazione e comune si cambiano da qui');
});

test('il dettaglio di un operatore non ha i dati del referente né il rinvio del link', async t => {
    const ui = await prepara(t, { righe: [OPERATORE_ATTIVO] });
    await ui.apriRiga('op-1');

    const pannello = ui.pannello();
    assert.equal(pannello.querySelector('.pannello-fatti li').textContent, 'Operatore interno del Banco');
    assert.equal(pannello.querySelector('.pannello-esito'), null, 'un account attivo non ha riquadro di stato');
    assert.deepEqual(pannello.querySelectorAll('dt').map(voce => voce.textContent), ['Creato il'], 'nessun referente');
    assert.deepEqual(ui.azioni(), [MODIFICA, REVOCA], 'nessun rinvio del link');
    assert.equal(pannello.querySelector('button[data-apri-modifica-anagrafica]'), null, 'solo le OPT');
});

test('un operatore che lavora in più comuni: «+N» nella riga, tutti i comuni nel dettaglio', async t => {
    const suPiuComuni = { ...OPERATORE_ATTIVO, altriComuni: ['Aversa', 'Marcianise'] };
    const ui = await prepara(t, { righe: [suPiuComuni] });

    const [riga] = ui.righe();
    assert.equal(riga.querySelector('.riga-fase').textContent, 'Operatore interno · Caserta +2');
    await ui.apriRiga('op-1');
    assert.equal(ui.pannello().querySelectorAll('.pannello-fatti li')[1].textContent, 'Caserta, Aversa e Marcianise');
});

test('i comuni dell’account: solo il comune del Banco se non ce ne sono altri', () => {
    const casi = [
        ['dettaglio senza altri comuni', comuniAccount, { comune: 'Caserta' }, 'Caserta'],
        ['dettaglio con un altro comune', comuniAccount, { comune: 'Caserta', altriComuni: ['Aversa'] }, 'Caserta e Aversa'],
        ['dettaglio senza comune del Banco', comuniAccount, { comune: undefined, altriComuni: ['Aversa'] }, undefined],
        ['riga con altri comuni vuoti', comuneRiga, { comune: 'Caserta', altriComuni: [] }, 'Caserta'],
        ['riga con un altro comune', comuneRiga, { comune: 'Caserta', altriComuni: ['Aversa'] }, 'Caserta +1']
    ];
    for (const [caso, comuni, account, atteso] of casi) assert.equal(comuni(account), atteso, caso);
});

test('il dettaglio di una OPT senza referente non mostra voci vuote', async t => {
    const senzaProfilo = { ...OPT_DA_ATTIVARE, referente: undefined, referenteTelefono: undefined };
    const ui = await prepara(t, { righe: [senzaProfilo] });
    await ui.apriRiga('opt-1');

    assert.deepEqual(ui.pannello().querySelectorAll('dt').map(voce => voce.textContent), ['Creato da', 'Creato il']);
    assert.deepEqual(ui.azioni(), [MODIFICA, REVOCA, RINVIA], 'senza referente il link si rinvia lo stesso');
});

test('il dettaglio di una OPT revocata dice cosa ritrova e offre solo la riattivazione', async t => {
    const ui = await prepara(t, { righe: [OPT_REVOCATA] });
    await ui.apriRiga('opt-2');

    assert.match(ui.pannello().querySelector('.pannello-esito').textContent,
        /^Accesso revocatoProfilo conservato fino al 1 dicembre 2031: riattivata, l’organizzazione lo ritroverà\.$/);
    assert.deepEqual(ui.azioni(), [RIATTIVA]);
});

test('chiuso il dettaglio, il fuoco torna alla riga che lo ha aperto e la riga non è più segnata', async t => {
    const ui = await prepara(t);
    await ui.apriRiga('opt-1');
    ui.pannello().querySelector('.pannello-chiudi').dispatch('click');

    const pulsante = ui.riga('opt-1').querySelector('button');
    assert.equal(ui.pannello().open, false);
    assert.equal(ui.documento.activeElement, pulsante, 'il fuoco torna alla riga');
    assert.equal(pulsante.hasAttribute('aria-current'), false, 'la riga non è più segnata');
});

test('riquadro dello stato: link scaduto, nessun link valido, nessun riquadro per un account attivo', t => {
    sostituisciGlobale(t, 'document', { createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag) });
    const DOPO_LA_SCADENZA = new Date('2026-12-20T10:00:00Z');
    const casi = [
        ['link scaduto', OPT_DA_ATTIVARE, DOPO_LA_SCADENZA, 'attesa', /È scaduto il 12 dic\.$/],
        ['nessun link valido', { stato: 'IN_ATTESA_DI_ATTIVAZIONE' }, ORA, 'attesa', /Nessun link valido: inviane uno nuovo\.$/],
        ['revocato', OPT_REVOCATA, ORA, 'no', /^Accesso revocato/]
    ];
    for (const [caso, account, ora, tono, testo] of casi) {
        const riquadro = riquadroStato(account, ora);
        assert.equal(riquadro.dataset.tono, tono, caso);
        assert.match(riquadro.textContent, testo, caso);
    }
    assert.equal(riquadroStato(OPERATORE_ATTIVO, ORA), null, 'un account attivo non ha riquadro');
});

test('rinvio del link: conferma, una sola POST, esito nel dettaglio e rilettura con la nuova scadenza', async t => {
    const { risposta, consegna } = rispostaInSospeso();
    const ui = await prepara(t, { risposte: { '/api/opt/opt-1/reinvia-invito': () => risposta } });
    await ui.apriRiga('opt-1');
    const invio = ui.pulsante(RINVIA).dispatch('click');
    await attendiGiri();

    assert.deepEqual(ui.conferme.at(-1), {
        titolo: 'Inviare un nuovo link di attivazione?', testo: 'Il link precedente smette di funzionare.',
        azione: 'Invia'
    });
    assert.equal(ui.esito().dataset.esito, 'attesa', 'esito in attesa mentre l’invio è in volo');
    assert.equal(ui.pulsante(RINVIA).disabled, true, 'niente doppio invio mentre il primo è in volo');

    ui.servi(() => pagina([{ ...OPT_DA_ATTIVARE, invitoInviatoIl: '2026-12-08T10:00:00Z', invitoScadenza: '2026-12-15T10:00:00Z' }]));
    consegna(riuscita({ messaggio: 'Nuovo link inviato a alfa@picus.test.' }));
    await invio;
    await attendiGiri();

    assert.deepEqual(ui.chiamate.map(chiamata => [chiamata.url, chiamata.metodo]), [['/api/opt/opt-1/reinvia-invito', 'POST']]);
    assert.deepEqual({ ...ui.esito().dataset, testo: ui.esito().textContent },
        { esito: 'ok', testo: 'Nuovo link inviato a alfa@picus.test.' });
    assert.match(ui.pannello().querySelector('.pannello-esito').textContent, /Link inviato il 8 dic alle 11:00\. Scade il 15 dic\./,
        'la rilettura porta la nuova scadenza');
    assert.equal(ui.pulsante(RINVIA).disabled, false, 'finito l’invio si può rinviare');
});

test('rinvio annullato: nessuna richiesta al server', async t => {
    const ui = await prepara(t, { conferma: () => false });
    await ui.apriRiga('opt-1');
    await ui.pulsante(RINVIA).dispatch('click');

    assert.equal(ui.conferme.length, 1, 'la conferma è stata chiesta');
    assert.deepEqual(ui.chiamate, []);
    assert.equal(ui.esito().textContent, '', 'nessun esito');
});

test('rinvio rifiutato: il testo del server resta nel dettaglio anche dopo una rilettura e si può riprovare', async t => {
    const ui = await prepara(t, {
        risposte: { '/api/opt/opt-1/reinvia-invito': rifiutata(409, { messaggio: 'L’account è già attivo.' }) }
    });
    await ui.apriRiga('opt-1');
    await ui.pulsante(RINVIA).dispatch('click');

    const errore = { esito: 'errore', testo: 'L’account è già attivo.' };
    assert.deepEqual({ ...ui.esito().dataset, testo: ui.esito().textContent }, errore);
    await ui.aggiorna();
    assert.deepEqual({ ...ui.esito().dataset, testo: ui.esito().textContent }, errore, 'l’errore resta dopo la rilettura');
    assert.equal(ui.pulsante(RINVIA).disabled, false, 'si può riprovare');
});

test('revoca: conferma con il nome, POST all’API del ruolo, poi riga e dettaglio revocati con la riattivazione', async t => {
    const ui = await prepara(t, {
        righe: [OPERATORE_ATTIVO],
        risposte: { '/api/operatori/op-1/revoca': riuscita({ messaggio: 'Accesso revocato.' }) }
    });
    await ui.apriRiga('op-1');
    ui.servi(() => pagina([{ ...OPERATORE_ATTIVO, stato: 'REVOCATO' }]));
    await ui.pulsante(REVOCA).dispatch('click');
    await attendiGiri();

    assert.deepEqual(ui.conferme.at(-1), {
        titolo: 'Revocare l’accesso di Mario Rossi?', testo: 'Non potrà più entrare in PICUS. Puoi riattivarlo quando vuoi.',
        azione: 'Revoca', pericolo: true
    });
    assert.deepEqual(ui.chiamate.map(chiamata => [chiamata.url, chiamata.metodo]), [['/api/operatori/op-1/revoca', 'POST']]);
    assert.equal(ui.riga('op-1').querySelector('.riga-quando').textContent, 'Revocato');
    assert.equal(ui.riga('op-1').dataset.stato, 'REVOCATO');
    assert.equal(ui.esito().textContent, '', 'riga e dettaglio dicono già che l’accesso è revocato');
    assert.deepEqual(ui.azioni(), [RIATTIVA], 'il dettaglio revocato offre solo la riattivazione');
});

test('una rilettura che sostituisce le righe durante la revoca tiene bloccata l’azione, e una più vecchia non annulla la revoca', async t => {
    const { risposta, consegna } = rispostaInSospeso();
    const ui = await prepara(t, { risposte: { '/api/opt/opt-1/revoca': () => risposta } });
    await ui.apriRiga('opt-1');
    const rigaIniziale = ui.riga('opt-1');
    const revoca = ui.pulsante(REVOCA).dispatch('click');
    await attendiGiri();

    await ui.aggiorna();
    assert.notEqual(ui.riga('opt-1'), rigaIniziale, 'la rilettura ha sostituito la riga');
    assert.deepEqual([REVOCA, RINVIA].map(testo => ui.pulsante(testo).disabled), [true, true],
        'le azioni restano bloccate mentre la revoca è in volo');

    consegna(riuscita({ messaggio: 'Accesso revocato.' }));
    await revoca;
    await attendiGiri();
    // La rilettura in sottofondo e una tardiva portano ancora la fotografia di prima della revoca.
    await ui.aggiorna();

    assert.equal(ui.riga('opt-1').querySelector('.riga-quando').textContent, 'Revocato');
    assert.deepEqual(ui.azioni(), [RIATTIVA], 'la rilettura vecchia non riporta le azioni di prima');
});

test('revoca rifiutata: errore nel dettaglio, account ancora attivo e revoca di nuovo possibile', async t => {
    const ui = await prepara(t, {
        righe: [OPERATORE_ATTIVO],
        risposte: { '/api/operatori/op-1/revoca': rifiutata(409, { messaggio: 'L’account è cambiato nel frattempo.' }) }
    });
    await ui.apriRiga('op-1');
    await ui.pulsante(REVOCA).dispatch('click');

    assert.deepEqual({ ...ui.esito().dataset, testo: ui.esito().textContent },
        { esito: 'errore', testo: 'L’account è cambiato nel frattempo.' });
    assert.equal(ui.riga('op-1').querySelector('.riga-quando').textContent, 'Attivo', 'l’account resta attivo');
    assert.equal(ui.pulsante(REVOCA).disabled, false, 'la revoca si può riprovare');
});

test('riattivazione: la conferma dice cosa ritrova l’OPT e il dettaglio passa allo stato restituito', async t => {
    const ui = await prepara(t, {
        righe: [OPT_REVOCATA],
        risposte: { '/api/opt/opt-2/riattiva': riuscita({ stato: 'ATTIVO', messaggio: 'Accesso riattivato.' }) }
    });
    await ui.apriRiga('opt-2');
    ui.servi(() => pagina([{ ...OPT_REVOCATA, stato: 'ATTIVO', conservatoFino: null, profiloConservato: null }]));
    await ui.pulsante(RIATTIVA).dispatch('click');
    await attendiGiri();

    assert.deepEqual(ui.conferme.at(-1), {
        titolo: 'Riattivare l’accesso di OPT Beta?',
        testo: 'Profilo conservato fino al 1 dicembre 2031: riattivata, l’organizzazione lo ritroverà.',
        azione: 'Riattiva'
    });
    assert.equal(ui.riga('opt-2').querySelector('.riga-quando').textContent, 'Attivo');
    assert.equal(ui.esito().textContent, 'Accesso riattivato.');
    assert.deepEqual(ui.azioni(), [MODIFICA, REVOCA], 'l’account riattivato si può di nuovo modificare e revocare');
});

test('una nuova azione toglie le conferme riuscite degli altri account ma non i loro errori', async t => {
    const ui = await prepara(t, {
        righe: [OPT_DA_ATTIVARE, OPERATORE_ATTIVO, { ...OPT_DA_ATTIVARE, id: 'opt-3', nome: 'OPT Gamma' }],
        risposte: {
            '/api/opt/opt-1/reinvia-invito': riuscita({ messaggio: 'Link inviato.' }),
            '/api/operatori/op-1/revoca': rifiutata(500, {}),
            '/api/opt/opt-3/reinvia-invito': riuscita({ messaggio: 'Link inviato a Gamma.' })
        }
    });
    for (const [id, azione] of [['opt-1', RINVIA], ['op-1', REVOCA], ['opt-3', RINVIA]]) {
        await ui.apriRiga(id);
        await ui.pulsante(azione).dispatch('click');
    }
    await attendiGiri();

    await ui.apriRiga('opt-1');
    assert.equal(ui.esito().textContent, '', 'la conferma del primo rinvio non resta dopo un’altra azione');
    await ui.apriRiga('op-1');
    assert.equal(ui.esito().dataset.esito, 'errore', 'l’errore della revoca resta');
    assert.match(ui.esito().textContent, /\S/, 'l’errore ha un testo');
});

test('se la rilettura toglie la riga con il fuoco, il fuoco va alla stessa riga ricaricata o a un controllo stabile', async t => {
    const ui = await prepara(t, { righe: [OPT_DA_ATTIVARE, OPERATORE_ATTIVO] });
    ui.riga('opt-1').querySelector('button').focus();
    await ui.aggiorna();
    await attendiGiri();
    assert.equal(ui.documento.activeElement, ui.riga('opt-1').querySelector('button'), 'il fuoco va alla stessa riga ricaricata');

    ui.servi(() => pagina([OPERATORE_ATTIVO]));
    await ui.aggiorna();
    await attendiGiri();
    assert.equal(ui.documento.activeElement, ui.titolo, 'senza ricerca visibile il fuoco va al titolo dell’elenco');

    const altrove = new NodoFinto('button');
    ui.documento.body.append(altrove);
    ui.riga('op-1').querySelector('button').focus();
    const { risposta, consegna } = rispostaInSospeso();
    ui.servi(() => risposta);
    const lettura = ui.aggiorna();
    altrove.focus();
    consegna(pagina([OPERATORE_ATTIVO]));
    await lettura;
    await attendiGiri();
    assert.equal(ui.documento.activeElement, altrove, 'un fuoco spostato altrove durante la rilettura resta lì');
});
