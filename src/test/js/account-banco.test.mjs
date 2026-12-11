/*
 * Elenco Account del Banco: righe compatte con pallino e stato, filtri a pillole con i conteggi di tutti gli account e
 * dettaglio nel pannello laterale, dove stanno le azioni. Le pagine arrivano dall'API in JSON, la prima all'avvio. Revoche, rinvii ed esiti restano coerenti anche quando una
 * rilettura sostituisce le righe o arriva in ritardo. Il pannello è quello vero, su un DOM minimo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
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

class DialogFinto extends NodoFinto {
    open = false;
    style = { setProperty() {}, removeProperty() {} };
    show() { this.open = true; }
    showModal() { this.open = true; }
    close() {
        if (!this.open) return;
        this.open = false;
        this.dispatchEvent({ type: 'close' });
    }
}

/** Un nodo è nel documento se ogni antenato lo tiene ancora tra i figli, fino al body. */
function collegato(nodo, body) {
    let attuale = nodo;
    while (attuale.parentElement) {
        if (!attuale.parentElement.children.includes(attuale)) return false;
        attuale = attuale.parentElement;
    }
    return attuale === body;
}

const attendi = async (giri = 20) => {
    for (let i = 0; i < giri; i++) await new Promise(resolve => setImmediate(resolve));
};

/** Pagina dell'elenco come la restituisce {@code GET /api/utenze/account}. */
const pagina = (righe, perStato = CONTEGGI) => ({ elementi: righe, pagina: 0, dimensione: 20, totale: righe.length, perStato });

async function prepara(t, { righe = [OPT_DA_ATTIVARE], conteggi = CONTEGGI, risposte = {}, conferma = () => true } = {}) {
    const documento = { activeElement: null };
    const body = new NodoFinto('body');
    for (const Classe of [NodoFinto, DialogFinto]) {
        Object.defineProperty(Classe.prototype, 'isConnected', { configurable: true, get() { return collegato(this, body); } });
    }
    Object.defineProperty(NodoFinto.prototype, 'elements', {
        configurable: true,
        get() { return { namedItem: nome => this.discendenti().find(nodo => nodo.name === nome) ?? null }; }
    });
    t.after(() => {
        delete NodoFinto.prototype.isConnected;
        delete DialogFinto.prototype.isConnected;
        delete NodoFinto.prototype.elements;
    });
    Object.assign(documento, {
        body,
        activeElement: body,
        createElement: tag => (tag === 'dialog' ? new DialogFinto(tag) : new NodoFinto(tag)),
        createElementNS: (_, tag) => new NodoFinto(tag),
        getElementById: id => body.discendenti().find(nodo => nodo.id === id) ?? null,
        querySelector: selettore => body.querySelector(selettore)
    });
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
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
        pannello: () => scheda.querySelector('.pannello-laterale'),
        pulsante: testo => ui.pannello().querySelectorAll('button').find(nodo => nodo.textContent.trim() === testo) ?? null,
        esito: () => ui.pannello().querySelector('.account-esito'),
        pillola: testo => utenti.querySelectorAll('.list-pill').find(nodo => nodo.textContent.startsWith(testo))
    };
    await attendi();
    return ui;
}

const riuscita = corpo => Response.json(corpo);
const rifiutata = (stato, corpo) => Response.json(corpo, { status: stato });

test('la prima pagina si legge dall’API all’avvio e diventa righe compatte con stato, ruolo e comune', async t => {
    const ui = await prepara(t, { righe: [OPT_DA_ATTIVARE, OPERATORE_ATTIVO, OPT_REVOCATA] });

    const [alfa, mario, beta] = ui.righe();
    assert.equal(alfa.querySelector('strong').textContent, 'OPT Alfa');
    assert.equal(alfa.querySelector('.riga-sotto').textContent, 'alfa@picus.test');
    assert.equal(alfa.querySelector('.riga-fase').textContent, 'OPT · Napoli');
    assert.equal(alfa.querySelector('.riga-quando').textContent, 'Da attivare');
    assert.equal(alfa.querySelector('.riga-punto').dataset.punto, 'attesa');
    assert.equal(mario.querySelector('.riga-fase').textContent, 'Operatore interno · Caserta');
    assert.equal(mario.querySelector('.riga-punto').dataset.punto, 'ok');
    assert.equal(beta.querySelector('.riga-quando').textContent, 'Revocato');
    assert.equal(beta.querySelector('.riga-punto').dataset.punto, 'spento');
    assert.deepEqual({ ...mario.dataset }, { id: 'op-1', stato: 'ATTIVO' }, 'la riga non porta i dati dell’account');
    assert.equal(ui.letture.length, 1, 'una sola lettura all’avvio');
});

test('un segnale delle utenze rilegge l’elenco da solo: account nuovi e stati cambiati compaiono senza ricaricare', async t => {
    const ui = await prepara(t, { righe: [OPT_DA_ATTIVARE] });
    assert.deepEqual(ui.iscrizioni.map(({ argomento }) => argomento), ['utenze']);

    ui.servi(() => pagina([{ ...OPT_DA_ATTIVARE, stato: 'ATTIVO' }, OPERATORE_ATTIVO]));
    await ui.iscrizioni[0].aggiorna({ automatica: true, segnale: true });
    await attendi();

    assert.equal(ui.letture.length, 2);
    assert.deepEqual(ui.righe().map(riga => riga.dataset.id), ['opt-1', 'op-1']);
    assert.equal(ui.riga('opt-1').dataset.stato, 'ATTIVO');
});

test('le pillole dello stato mostrano i conteggi di tutti gli account e chiedono al server la pagina filtrata', async t => {
    const ui = await prepara(t);
    assert.deepEqual(ui.utenti.querySelectorAll('.list-pill').map(pillola => pillola.textContent),
        ['Tutti10', 'Attivi7', 'Da attivare2', 'Revocati1']);

    ui.servi(() => pagina([OPT_REVOCATA], { ATTIVO: 7, IN_ATTESA_DI_ATTIVAZIONE: 1, REVOCATO: 2 }));
    await ui.pillola('Revocati').dispatch('click');
    await attendi();

    assert.equal(new URLSearchParams(ui.letture.at(-1)).get('stato'), 'REVOCATO');
    assert.equal(ui.pillola('Revocati').getAttribute('aria-pressed'), 'true');
    assert.deepEqual(ui.righe().map(riga => riga.dataset.id), ['opt-2']);
    assert.equal(ui.pillola('Tutti').textContent, 'Tutti10');
    assert.equal(ui.pillola('Da attivare').textContent, 'Da attivare1');
});

test('il dettaglio di una OPT da attivare: fatti, link inviato e scadenza, referente, chi l’ha creata e le azioni', async t => {
    const ui = await prepara(t);
    await ui.apriRiga('opt-1');

    const pannello = ui.pannello();
    assert.equal(pannello.open, true);
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'OPT Alfa');
    assert.equal(ui.documento.activeElement, pannello.querySelector('.pannello-titolo'));
    assert.equal(ui.riga('opt-1').querySelector('button').getAttribute('aria-current'), 'true');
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
    assert.ok(ui.pulsante('Modifica'), 'l’email di accesso si cambia da qui');
    assert.ok(ui.pulsante('Revoca'));
    assert.ok(ui.pulsante('Rinvia il link di attivazione'));
    assert.equal(ui.pulsante('Riattiva l’accesso'), null);
});

test('il dettaglio di un operatore non ha i dati del referente né il rinvio del link', async t => {
    const ui = await prepara(t, { righe: [OPERATORE_ATTIVO] });
    await ui.apriRiga('op-1');

    const pannello = ui.pannello();
    assert.equal(pannello.querySelector('.pannello-fatti li').textContent, 'Operatore interno del Banco');
    assert.equal(pannello.querySelector('.pannello-esito'), null, 'un account attivo non ha riquadro di stato');
    assert.deepEqual(pannello.querySelectorAll('dt').map(voce => voce.textContent), ['Creato il']);
    assert.equal(ui.pulsante('Rinvia il link di attivazione'), null);
    assert.ok(ui.pulsante('Modifica'));
    assert.ok(ui.pulsante('Revoca'));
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
    assert.equal(comuniAccount({ comune: 'Caserta' }), 'Caserta');
    assert.equal(comuniAccount({ comune: 'Caserta', altriComuni: ['Aversa'] }), 'Caserta e Aversa');
    assert.equal(comuniAccount({ comune: undefined, altriComuni: ['Aversa'] }), undefined);
    assert.equal(comuneRiga({ comune: 'Caserta', altriComuni: [] }), 'Caserta');
    assert.equal(comuneRiga({ comune: 'Caserta', altriComuni: ['Aversa'] }), 'Caserta +1');
});

test('il dettaglio di una OPT senza referente non mostra voci vuote', async t => {
    const senzaProfilo = { ...OPT_DA_ATTIVARE, referente: undefined, referenteTelefono: undefined };
    const ui = await prepara(t, { righe: [senzaProfilo] });
    await ui.apriRiga('opt-1');

    assert.deepEqual(ui.pannello().querySelectorAll('dt').map(voce => voce.textContent), ['Creato da', 'Creato il']);
    assert.ok(ui.pulsante('Rinvia il link di attivazione'));
});

test('il dettaglio di una OPT revocata dice cosa ritrova e offre solo la riattivazione', async t => {
    const ui = await prepara(t, { righe: [OPT_REVOCATA] });
    await ui.apriRiga('opt-2');

    assert.match(ui.pannello().querySelector('.pannello-esito').textContent,
        /^Accesso revocatoProfilo conservato fino al 1 dicembre 2031: riattivata, l’organizzazione lo ritroverà\.$/);
    assert.equal(ui.pulsante('Modifica'), null);
    assert.equal(ui.pulsante('Revoca'), null);
    assert.ok(ui.pulsante('Riattiva l’accesso'));
});

test('chiuso il dettaglio, il fuoco torna alla riga che lo ha aperto e la riga non è più segnata', async t => {
    const ui = await prepara(t);
    await ui.apriRiga('opt-1');
    ui.pannello().querySelector('.pannello-chiudi').dispatch('click');

    const pulsante = ui.riga('opt-1').querySelector('button');
    assert.equal(ui.pannello().open, false);
    assert.equal(ui.documento.activeElement, pulsante);
    assert.equal(pulsante.hasAttribute('aria-current'), false);
});

test('riquadro dello stato: link scaduto, nessun link valido, nessun riquadro per un account attivo', () => {
    const documento = { createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag) };
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    try {
        const dopo = new Date('2026-12-20T10:00:00Z');
        assert.match(riquadroStato(OPT_DA_ATTIVARE, dopo).textContent, /È scaduto il 12 dic\.$/);
        const senzaLink = riquadroStato({ stato: 'IN_ATTESA_DI_ATTIVAZIONE' }, ORA);
        assert.equal(senzaLink.dataset.tono, 'attesa');
        assert.match(senzaLink.textContent, /Nessun link valido: inviane uno nuovo\.$/);
        assert.equal(riquadroStato(OPERATORE_ATTIVO, ORA), null);
        assert.equal(riquadroStato(OPT_REVOCATA, ORA).dataset.tono, 'no');
    } finally {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    }
});

test('rinvio del link: conferma, una sola POST, esito nel dettaglio e rilettura con la nuova scadenza', async t => {
    let rispondi;
    const ui = await prepara(t, {
        risposte: { '/api/opt/opt-1/reinvia-invito': () => new Promise(resolve => { rispondi = resolve; }) }
    });
    await ui.apriRiga('opt-1');
    const invio = ui.pulsante('Rinvia il link di attivazione').dispatch('click');
    await attendi();

    assert.deepEqual(ui.conferme.at(-1), {
        titolo: 'Inviare un nuovo link di attivazione?', testo: 'Il link precedente smette di funzionare.',
        azione: 'Invia'
    });
    assert.equal(ui.esito().dataset.esito, 'attesa');
    assert.equal(ui.pulsante('Rinvia il link di attivazione').disabled, true, 'niente doppio invio mentre il primo è in volo');

    ui.servi(() => pagina([{ ...OPT_DA_ATTIVARE, invitoInviatoIl: '2026-12-08T10:00:00Z', invitoScadenza: '2026-12-15T10:00:00Z' }]));
    rispondi(riuscita({ messaggio: 'Nuovo link inviato a alfa@picus.test.' }));
    await invio;
    await attendi();

    assert.deepEqual(ui.chiamate.map(chiamata => [chiamata.url, chiamata.metodo]), [['/api/opt/opt-1/reinvia-invito', 'POST']]);
    assert.equal(ui.esito().dataset.esito, 'ok');
    assert.equal(ui.esito().textContent, 'Nuovo link inviato a alfa@picus.test.');
    assert.match(ui.pannello().querySelector('.pannello-esito').textContent, /Link inviato il 8 dic alle 11:00\. Scade il 15 dic\./);
    assert.equal(ui.pulsante('Rinvia il link di attivazione').disabled, false);
});

test('rinvio annullato: nessuna richiesta al server', async t => {
    const ui = await prepara(t, { conferma: () => false });
    await ui.apriRiga('opt-1');
    await ui.pulsante('Rinvia il link di attivazione').dispatch('click');

    assert.equal(ui.conferme.length, 1);
    assert.deepEqual(ui.chiamate, []);
    assert.equal(ui.esito().textContent, '');
});

test('rinvio rifiutato: il testo del server resta nel dettaglio anche dopo una rilettura e si può riprovare', async t => {
    const ui = await prepara(t, {
        risposte: { '/api/opt/opt-1/reinvia-invito': rifiutata(409, { messaggio: 'L’account è già attivo.' }) }
    });
    await ui.apriRiga('opt-1');
    await ui.pulsante('Rinvia il link di attivazione').dispatch('click');

    assert.equal(ui.esito().dataset.esito, 'errore');
    assert.equal(ui.esito().textContent, 'L’account è già attivo.');
    await ui.aggiorna();
    assert.equal(ui.esito().textContent, 'L’account è già attivo.');
    assert.equal(ui.pulsante('Rinvia il link di attivazione').disabled, false);
});

test('revoca: conferma con il nome, POST all’API del ruolo, poi riga e dettaglio revocati con la riattivazione', async t => {
    const ui = await prepara(t, {
        righe: [OPERATORE_ATTIVO],
        risposte: { '/api/operatori/op-1/revoca': riuscita({ messaggio: 'Accesso revocato.' }) }
    });
    await ui.apriRiga('op-1');
    ui.servi(() => pagina([{ ...OPERATORE_ATTIVO, stato: 'REVOCATO' }]));
    await ui.pulsante('Revoca').dispatch('click');
    await attendi();

    assert.deepEqual(ui.conferme.at(-1), {
        titolo: 'Revocare l’accesso di Mario Rossi?', testo: 'Non potrà più entrare in PICUS. Puoi riattivarlo quando vuoi.',
        azione: 'Revoca', pericolo: true
    });
    assert.deepEqual(ui.chiamate.map(chiamata => [chiamata.url, chiamata.metodo]), [['/api/operatori/op-1/revoca', 'POST']]);
    assert.equal(ui.riga('op-1').querySelector('.riga-quando').textContent, 'Revocato');
    assert.equal(ui.riga('op-1').dataset.stato, 'REVOCATO');
    assert.equal(ui.esito().textContent, 'Accesso revocato.');
    assert.equal(ui.pulsante('Revoca'), null);
    assert.ok(ui.pulsante('Riattiva l’accesso'));
});

test('una rilettura che sostituisce le righe durante la revoca tiene bloccata l’azione, e una più vecchia non annulla la revoca', async t => {
    let rispondi;
    const ui = await prepara(t, {
        risposte: { '/api/opt/opt-1/revoca': () => new Promise(resolve => { rispondi = resolve; }) }
    });
    await ui.apriRiga('opt-1');
    const rigaIniziale = ui.riga('opt-1');
    const revoca = ui.pulsante('Revoca').dispatch('click');
    await attendi();

    await ui.aggiorna();
    assert.notEqual(ui.riga('opt-1'), rigaIniziale, 'la rilettura ha sostituito la riga');
    assert.equal(ui.pulsante('Revoca').disabled, true);
    assert.equal(ui.pulsante('Rinvia il link di attivazione').disabled, true);

    rispondi(riuscita({ messaggio: 'Accesso revocato.' }));
    await revoca;
    await attendi();
    // La rilettura in sottofondo e una tardiva portano ancora la fotografia di prima della revoca.
    await ui.aggiorna();

    assert.equal(ui.riga('opt-1').querySelector('.riga-quando').textContent, 'Revocato');
    assert.equal(ui.pulsante('Rinvia il link di attivazione'), null);
    assert.ok(ui.pulsante('Riattiva l’accesso'));
});

test('revoca rifiutata: errore nel dettaglio, account ancora attivo e revoca di nuovo possibile', async t => {
    const ui = await prepara(t, {
        righe: [OPERATORE_ATTIVO],
        risposte: { '/api/operatori/op-1/revoca': rifiutata(409, { messaggio: 'L’account è cambiato nel frattempo.' }) }
    });
    await ui.apriRiga('op-1');
    await ui.pulsante('Revoca').dispatch('click');

    assert.equal(ui.esito().dataset.esito, 'errore');
    assert.equal(ui.esito().textContent, 'L’account è cambiato nel frattempo.');
    assert.equal(ui.riga('op-1').querySelector('.riga-quando').textContent, 'Attivo');
    assert.equal(ui.pulsante('Revoca').disabled, false);
});

test('riattivazione: la conferma dice cosa ritrova l’OPT e il dettaglio passa allo stato restituito', async t => {
    const ui = await prepara(t, {
        righe: [OPT_REVOCATA],
        risposte: { '/api/opt/opt-2/riattiva': riuscita({ stato: 'ATTIVO', messaggio: 'Accesso riattivato.' }) }
    });
    await ui.apriRiga('opt-2');
    ui.servi(() => pagina([{ ...OPT_REVOCATA, stato: 'ATTIVO', conservatoFino: null, profiloConservato: null }]));
    await ui.pulsante('Riattiva l’accesso').dispatch('click');
    await attendi();

    assert.deepEqual(ui.conferme.at(-1), {
        titolo: 'Riattivare l’accesso di OPT Beta?',
        testo: 'Profilo conservato fino al 1 dicembre 2031: riattivata, l’organizzazione lo ritroverà.',
        azione: 'Riattiva'
    });
    assert.equal(ui.riga('opt-2').querySelector('.riga-quando').textContent, 'Attivo');
    assert.equal(ui.esito().textContent, 'Accesso riattivato.');
    assert.equal(ui.pulsante('Riattiva l’accesso'), null);
    assert.ok(ui.pulsante('Revoca'));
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
    await ui.apriRiga('opt-1');
    await ui.pulsante('Rinvia il link di attivazione').dispatch('click');
    await ui.apriRiga('op-1');
    await ui.pulsante('Revoca').dispatch('click');
    await ui.apriRiga('opt-3');
    await ui.pulsante('Rinvia il link di attivazione').dispatch('click');
    await attendi();

    await ui.apriRiga('opt-1');
    assert.equal(ui.esito().textContent, '', 'la conferma del primo rinvio non resta dopo un’altra azione');
    await ui.apriRiga('op-1');
    assert.equal(ui.esito().dataset.esito, 'errore');
    assert.match(ui.esito().textContent, /\S/);
});

test('se la rilettura toglie la riga con il fuoco, il fuoco va alla stessa riga ricaricata o a un controllo stabile', async t => {
    const ui = await prepara(t, { righe: [OPT_DA_ATTIVARE, OPERATORE_ATTIVO] });
    ui.riga('opt-1').querySelector('button').focus();
    await ui.aggiorna();
    await attendi();
    assert.equal(ui.documento.activeElement, ui.riga('opt-1').querySelector('button'));

    ui.servi(() => pagina([OPERATORE_ATTIVO]));
    await ui.aggiorna();
    await attendi();
    assert.equal(ui.documento.activeElement, ui.titolo, 'senza ricerca visibile il fuoco va al titolo dell’elenco');

    const altrove = new NodoFinto('button');
    ui.documento.body.append(altrove);
    ui.riga('op-1').querySelector('button').focus();
    let rilascia;
    ui.servi(() => new Promise(resolve => { rilascia = resolve; }));
    const lettura = ui.aggiorna();
    altrove.focus();
    rilascia(pagina([OPERATORE_ATTIVO]));
    await lettura;
    await attendi();
    assert.equal(ui.documento.activeElement, altrove, 'un fuoco spostato altrove durante la rilettura resta lì');
});
