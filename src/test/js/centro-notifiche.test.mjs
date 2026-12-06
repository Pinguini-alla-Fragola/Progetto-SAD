import test from 'node:test';
import assert from 'node:assert/strict';
import { setImmediate } from 'node:timers/promises';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    API_NOTIFICHE, collegaCentroNotifiche, dettaglioNotifica, indirizzoNotifica, indirizzoPagina, motivoErrore, rigaNotifica,
    testoCampanella, testoVuoto, titoloNotifica
} from '../../main/resources/static/js/centro-notifiche.js';
import { inSerie, mostraContatoreVoce, numeroMostrato, quandoTornaVisibile } from '../../main/resources/static/js/contatori.js';
import { avviaRichiesteNuove, API_RICHIESTE_NUOVE } from '../../main/resources/static/js/richieste-nuove.js';
import { comunicazioneDaAprire, indirizzoComunicazione } from '../../main/resources/static/js/apertura-comunicazione.js';
import { ElencoComunicazioni } from '../../main/resources/static/js/elenco-comunicazioni.js';

const RICHIESTA = '11111111-1111-4111-8111-111111111111';
const CONTATTO = '22222222-2222-4222-8222-222222222222';

function conDocumento(t) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const documento = {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag)
    };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document);
    return documento;
}

test('ogni notifica apre il contatto, la pratica con il ritorno giusto, la comunicazione o il monitoraggio', () => {
    assert.equal(indirizzoNotifica({ tipo: 'RICHIESTA_DISPONIBILITA', richiestaId: RICHIESTA, contattoId: CONTATTO }, 'opt'),
        '/richieste/contatti/' + CONTATTO);
    assert.equal(indirizzoNotifica({ tipo: 'RICHIESTA_RIFIUTATA', richiestaId: RICHIESTA }, 'opt'),
        `/richieste/${RICHIESTA}?da=mie`);
    assert.equal(indirizzoNotifica({ tipo: 'RICHIESTA_ANNULLATA', richiestaId: RICHIESTA }, 'operatore'),
        `/richieste/${RICHIESTA}?da=avvisi`);
    assert.equal(indirizzoNotifica({ tipo: 'ACCORDO_CONFERMATO', richiestaId: RICHIESTA }, 'opt'), `/richieste/${RICHIESTA}`);
    assert.equal(indirizzoNotifica({ tipo: 'RISPOSTA_DISPONIBILE', richiestaId: RICHIESTA }, 'banco'),
        `/richieste/${RICHIESTA}?da=coda`);
    assert.equal(indirizzoNotifica({ tipo: 'RICHIESTA_ANNULLATA', richiestaId: RICHIESTA }, 'banco'),
        `/richieste/${RICHIESTA}?da=coda`);
    assert.equal(indirizzoNotifica({ tipo: 'PROMEMORIA_RICEVUTO', comunicazioneId: 'c 1' }, 'operatore'),
        '/operatore/dashboard?comunicazione=c%201#comunicazioni');
    assert.equal(indirizzoComunicazione('opt', 'c1'), '/opt/dashboard?comunicazione=c1#comunicazioni');
    assert.equal(indirizzoNotifica({ tipo: 'SCHEDE_TRIMESTRE_COMPLETE', anno: 2026, trimestre: 3 }, 'banco'),
        '/banco/dashboard#rendicontazione');
});

test('il dettaglio mostra solo misura e comune o il trimestre, mai altro', () => {
    const comuni = new Map([['napoli', 'Napoli']]);
    assert.equal(dettaglioNotifica({ nomeMisura: 'Pasto caldo', comuneCodice: 'napoli' }, comuni), 'Pasto caldo · Napoli');
    assert.equal(dettaglioNotifica({ nomeMisura: 'Pasto caldo', comuneCodice: 'ignoto' }, comuni), 'Pasto caldo · ignoto');
    assert.equal(dettaglioNotifica({ nomeMisura: null, comuneCodice: null }), '');
    assert.equal(dettaglioNotifica({ anno: 2026, trimestre: 3 }), '3° trimestre 2026');
    assert.equal(titoloNotifica({ tipo: 'SCONOSCIUTO' }), 'Notifica');
});

test('la campanella dice quante sono le non lette e il numero si ferma a 99+', () => {
    assert.equal(testoCampanella(0), 'Notifiche');
    assert.equal(testoCampanella(1), 'Notifiche, 1 non letta');
    assert.equal(testoCampanella(7), 'Notifiche, 7 non lette');
    assert.equal(numeroMostrato(7), '7');
    assert.equal(numeroMostrato(99), '99');
    assert.equal(numeroMostrato(100), '99+');
});

test('i filtri diventano parametri della pagina e il testo dell’elenco vuoto', () => {
    assert.equal(indirizzoPagina({ categoria: '', soloNonLette: false }, 0), '/api/notifiche?pagina=0&dimensione=20');
    assert.equal(indirizzoPagina({ categoria: 'disponibilita', soloNonLette: true }, 2),
        '/api/notifiche?pagina=2&dimensione=20&categoria=disponibilita&nonLette=true');
    assert.equal(testoVuoto({ categoria: '', etichetta: 'Tutte', soloNonLette: false }), 'Nessuna notifica.');
    assert.equal(testoVuoto({ categoria: 'richieste', etichetta: 'Richieste', soloNonLette: true }),
        'Nessuna notifica non letta in Richieste.');
});

test('un errore mostra il testo del server, o chiede di controllare la connessione se la rete non risponde', () => {
    assert.equal(motivoErrore(Object.assign(new Error('La risorsa richiesta non è disponibile.'), { stato: 404 })),
        'La risorsa richiesta non è disponibile.');
    assert.equal(motivoErrore(new TypeError('Failed to fetch')), 'Controlla la connessione e riprova.');
});

test('una riga non letta ha il testo per i lettori di schermo e il pulsante, una letta solo il collegamento', t => {
    conDocumento(t);
    const aperte = [];
    const segnate = [];
    const contesto = {
        area: 'opt', comuni: new Map([['napoli', 'Napoli']]),
        apri: (notifica, collegamento, evento) => aperte.push([notifica.id, collegamento.href, evento.button]),
        segna: notifica => segnate.push(notifica.id)
    };
    const nuova = rigaNotifica({
        id: 'n1', tipo: 'RICHIESTA_RIFIUTATA', categoria: 'RICHIESTE', registrataIl: '2026-12-06T15:05:00Z', lettaIl: null,
        richiestaId: RICHIESTA, nomeMisura: 'Pasto caldo', comuneCodice: 'napoli'
    }, contesto);
    assert.equal(nuova.dataset.letta, 'false');
    const collegamento = nuova.querySelector('a');
    assert.equal(collegamento.href, `/richieste/${RICHIESTA}?da=mie`);
    assert.match(collegamento.textContent, /^Richiesta rifiutata, non lettaPasto caldo · Napoli6 dic 2026, 16:05$/);
    assert.equal(nuova.querySelector('time').dateTime, '2026-12-06T15:05:00Z');
    const pulsante = nuova.querySelector('button');
    assert.equal(pulsante.textContent, 'Segna come letta: Richiesta rifiutata del 6 dic 2026, 16:05');
    pulsante.dispatchEvent({ type: 'click' });
    collegamento.dispatchEvent({ type: 'click', button: 0 });
    assert.deepEqual(segnate, ['n1']);
    assert.deepEqual(aperte, [['n1', `/richieste/${RICHIESTA}?da=mie`, 0]]);

    const letta = rigaNotifica({
        id: 'n2', tipo: 'COMUNICAZIONE_RICEVUTA', registrataIl: '2026-12-06T10:00:00Z', lettaIl: '2026-12-06T11:00:00Z',
        comunicazioneId: 'c1'
    }, contesto);
    assert.equal(letta.dataset.letta, 'true');
    assert.equal(letta.querySelector('button'), null);
    assert.equal(letta.querySelector('.sr-only'), null);
    assert.equal(letta.querySelector('.notifica-dettaglio'), null);
});

test('gli aggiornamenti di un contatore vanno uno alla volta e una richiesta durante la lettura non va persa', async t => {
    t.mock.method(console, 'warn', () => {});
    let letture = 0;
    let rilascia;
    const aggiorna = inSerie(() => {
        letture++;
        return letture === 1 ? new Promise(fine => { rilascia = fine; }) : Promise.reject(new Error('rete'));
    }, 'Contatore di prova');
    const prima = aggiorna();
    void aggiorna();
    void aggiorna();
    assert.equal(letture, 1);
    rilascia();
    await prima;
    await setImmediate();
    assert.equal(letture, 2, 'le richieste arrivate durante la lettura diventano una sola rilettura');
    assert.equal(console.warn.mock.callCount(), 1, 'l’errore resta nella console e non interrompe la pagina');
});

test('il contatore si rilegge quando la scheda torna visibile o la pagina torna dalla cache', () => {
    const finestra = new EventTarget();
    const documento = Object.assign(new EventTarget(), { visibilityState: 'hidden', defaultView: finestra });
    let chiamate = 0;
    quandoTornaVisibile(() => { chiamate++; }, documento);
    documento.dispatchEvent(new Event('visibilitychange'));
    documento.visibilityState = 'visible';
    documento.dispatchEvent(new Event('visibilitychange'));
    finestra.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: false }));
    finestra.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }));
    assert.equal(chiamate, 2);
});

test('il contatore di una voce mostra il numero, ha il testo accessibile e sparisce a zero', t => {
    conDocumento(t);
    const voce = new NodoFinto('a');
    mostraContatoreVoce(voce, 120, '120 richieste nuove');
    const contatore = voce.querySelector('.contatore-notifiche');
    assert.equal(contatore.children[0].textContent, '99+');
    assert.equal(contatore.children[0].getAttribute('aria-hidden'), 'true');
    assert.equal(contatore.querySelector('.sr-only').textContent, '120 richieste nuove');
    mostraContatoreVoce(voce, 0, '');
    assert.equal(voce.querySelector('.contatore-notifiche'), null);
});

test('il Banco vede le richieste nuove su ogni voce «Richieste» del menu', async t => {
    conDocumento(t);
    const voci = [new NodoFinto('a'), new NodoFinto('a')];
    const documento = Object.assign(new EventTarget(), { querySelectorAll: () => voci });
    const letti = [];
    const aggiorna = avviaRichiesteNuove(documento, { leggi: async url => { letti.push(url); return { nuove: 1 }; } });
    await setImmediate();
    assert.deepEqual(letti, [API_RICHIESTE_NUOVE]);
    for (const voce of voci) assert.equal(voce.querySelector('.sr-only').textContent, '1 richiesta nuova');
    assert.equal(typeof aggiorna, 'function');
    assert.equal(avviaRichiesteNuove(Object.assign(new EventTarget(), { querySelectorAll: () => [] })), null);
});

const ETICHETTE = { '': 'Tutte', richieste: 'Richieste', disponibilita: 'Disponibilità', comunicazioni: 'Comunicazioni' };

/** Lascia finire letture e aggiornamenti in coda, che passano da più promesse. */
async function attendi() {
    for (let giro = 0; giro < 12; giro++) await setImmediate();
}

/** Notifica del server: la numero 0 è la più recente, ogni numero in più è un minuto prima. */
function notifica(numero, { letta = false, ...altro } = {}) {
    return {
        id: 'n' + numero, tipo: 'RICHIESTA_RIFIUTATA', categoria: 'RICHIESTE',
        registrataIl: new Date(Date.UTC(2026, 11, 6, 15, 0) - numero * 60000).toISOString(),
        lettaIl: letta ? '2026-12-06T16:00:00.000Z' : null,
        richiestaId: RICHIESTA, nomeMisura: 'Pasto caldo', comuneCodice: 'napoli', ...altro
    };
}

const DISPONIBILITA = { categoria: 'DISPONIBILITA', tipo: 'RICHIESTA_DISPONIBILITA', contattoId: CONTATTO };
const COMUNICAZIONE = {
    categoria: 'COMUNICAZIONI', tipo: 'COMUNICAZIONE_RICEVUTA', richiestaId: null, comunicazioneId: 'c1',
    nomeMisura: null, comuneCodice: null
};

/** API finta del centro notifiche: filtra, pagina e segna come il server, e registra le chiamate. */
function serverFinto(notifiche) {
    const chiamate = [];
    const stato = { notifiche, guasto: null, elencoGuasto: null, nonTrovata: false, comuniGuasti: false, trattieni: null };
    const leggi = async (url, opzioni = {}) => {
        chiamate.push([opzioni.method ?? 'GET', url]);
        const indirizzo = new URL(url, 'http://picus.test');
        const parametri = indirizzo.searchParams;
        if (indirizzo.pathname === '/api/catalogo/comuni') {
            if (stato.comuniGuasti) throw new TypeError('Failed to fetch');
            return [{ codice: 'napoli', nome: 'Napoli' }];
        }
        if (indirizzo.pathname === API_NOTIFICHE && stato.trattieni) await stato.trattieni;
        if (stato.guasto) throw stato.guasto;
        const nonLette = () => stato.notifiche.filter(voce => !voce.lettaIl);
        if (indirizzo.pathname === API_NOTIFICHE + '/non-lette') return { nonLette: nonLette().length };
        if (indirizzo.pathname === API_NOTIFICHE + '/lettura') {
            const categoria = parametri.get('categoria')?.toUpperCase();
            const lette = nonLette().filter(voce => (!categoria || voce.categoria === categoria)
                && voce.registrataIl <= parametri.get('fino'));
            for (const voce of lette) voce.lettaIl = '2026-12-06T17:00:00.000Z';
            return { lette: lette.length };
        }
        const singola = indirizzo.pathname.match(/^\/api\/notifiche\/([^/]+)\/lettura$/);
        if (singola) {
            if (stato.nonTrovata) throw Object.assign(new Error('La risorsa richiesta non è disponibile.'), { stato: 404 });
            stato.notifiche.find(voce => voce.id === singola[1]).lettaIl = '2026-12-06T17:00:00.000Z';
            return undefined;
        }
        if (stato.elencoGuasto) throw stato.elencoGuasto;
        const categoria = parametri.get('categoria')?.toUpperCase();
        const scelte = stato.notifiche.filter(voce => (!categoria || voce.categoria === categoria)
            && (parametri.get('nonLette') !== 'true' || !voce.lettaIl));
        const pagina = Number(parametri.get('pagina'));
        const dimensione = Number(parametri.get('dimensione'));
        // Copie, come un JSON appena letto: il pannello non tocca gli oggetti del server.
        return { elementi: scelte.slice(pagina * dimensione, (pagina + 1) * dimensione).map(voce => ({ ...voce })), totale: scelte.length };
    };
    return { leggi, chiamate, stato };
}

/**
 * Campanella e pannello come nel frammento centro-notifiche.html, con documento e finestra finti. Il DOM finto non
 * conosce :checked, quindi i filtri rispondono da soli a «input:checked».
 */
function montaCentro(t, server, { area = 'opt', filtri = ['', 'richieste', 'disponibilita', 'comunicazioni'] } = {}) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const documento = Object.assign(new EventTarget(), {
        activeElement: null, visibilityState: 'visible',
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag)
    });
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document);
    const visitate = [];
    const finestra = Object.assign(new EventTarget(), {
        innerWidth: 1440, requestAnimationFrame: () => 1, location: { assign: url => visitate.push(url) }
    });
    documento.defaultView = finestra;

    const nodo = (tag, attributi = {}, id = null) => {
        const elemento = new NodoFinto(tag, { id });
        for (const [nome, valore] of Object.entries(attributi)) elemento.setAttribute(nome, valore);
        return elemento;
    };
    const campanella = nodo('button', { 'data-campanella': '', popovertarget: 'centro-notifiche' });
    const contatore = nodo('span', { 'data-contatore': '' });
    contatore.hidden = true;
    campanella.append(contatore);
    const titolo = nodo('h2', {}, 'centro-notifiche-titolo');
    const tutte = nodo('button', { 'data-tutte-lette': '' });
    const gruppo = nodo('fieldset', { 'data-filtri': '' });
    const scelte = filtri.map((valore, indice) => {
        const input = nodo('input', { type: 'radio' });
        Object.assign(input, { value: valore, checked: indice === 0 });
        const etichetta = nodo('span');
        etichetta.textContent = ETICHETTE[valore];
        input.nextElementSibling = etichetta;
        gruppo.append(Object.assign(nodo('label'), { className: 'notifiche-filtro' }));
        gruppo.children.at(-1).append(input, etichetta);
        return input;
    });
    gruppo.querySelector = selettore => selettore === 'input:checked'
        ? scelte.find(input => input.checked) ?? null
        : NodoFinto.prototype.querySelector.call(gruppo, selettore);
    const solo = nodo('input', { 'data-solo-non-lette': '' });
    solo.checked = false;
    const stato = nodo('p', { 'data-stato-notifiche': '' });
    const riprova = nodo('button', { 'data-riprova': '' });
    const elenco = nodo('ol', { 'data-elenco-notifiche': '' });
    const altre = nodo('button', { 'data-altre-notifiche': '' });
    for (const nascosto of [tutte, riprova, altre]) nascosto.hidden = true;
    const pannello = nodo('div', {}, 'centro-notifiche');
    pannello.dataset.area = area;
    Object.assign(pannello, { ownerDocument: documento, hidePopover() {} });
    pannello.append(titolo, tutte, gruppo, solo, stato, riprova, elenco, altre);
    const annuncio = nodo('p', { 'data-annuncio-notifiche': '' });
    const pagina = nodo('body');
    pagina.append(campanella, pannello, annuncio);
    documento.getElementById = id => pagina.discendenti().find(elemento => elemento.id === id) ?? null;
    documento.querySelector = selettore => pagina.querySelector(selettore);

    const centro = collegaCentroNotifiche(documento, { leggi: server.leggi, finestra });
    return {
        centro, documento, visitate, campanella, contatore, titolo, tutte, solo, stato, riprova, elenco, altre, annuncio,
        pannello,
        apri: () => pannello.dispatchEvent({ type: 'toggle', newState: 'open' }),
        chiudi: () => pannello.dispatchEvent({ type: 'toggle', newState: 'closed' }),
        scegli(valore) {
            for (const input of scelte) input.checked = input.value === valore;
            gruppo.dispatchEvent({ type: 'change' });
        },
        collegamenti: () => elenco.children.map(voce => voce.querySelector('a'))
    };
}

const letture = (server, prefisso) => server.chiamate.filter(([metodo, url]) => metodo === 'GET' && url.startsWith(prefisso));

test('senza i nomi dei comuni le notifiche mostrano il codice e la pagina resta usabile', async t => {
    t.mock.method(console, 'warn', () => {});
    const server = serverFinto([notifica(1)]);
    server.stato.comuniGuasti = true;
    const centro = montaCentro(t, server);
    centro.apri();
    await attendi();
    assert.match(centro.elenco.children[0].textContent, /Pasto caldo · napoli/);
    assert.equal(console.warn.mock.callCount(), 1);
    server.stato.comuniGuasti = false;
    centro.apri();
    await attendi();
    assert.match(centro.elenco.children[0].textContent, /Pasto caldo · Napoli/, 'alla riapertura i nomi si rileggono');
});

test('la campanella conta le non lette; il pannello mostra le più recenti e carica le altre una pagina alla volta', async t => {
    const server = serverFinto(Array.from({ length: 25 }, (_, numero) => notifica(numero, { letta: numero >= 3 })));
    const centro = montaCentro(t, server);
    await attendi();
    assert.equal(centro.centro.area, 'opt');
    assert.equal(centro.contatore.hidden, false);
    assert.equal(centro.contatore.textContent, '3');
    assert.equal(centro.campanella.getAttribute('aria-label'), 'Notifiche, 3 non lette');
    assert.equal(centro.annuncio.textContent, '', 'all\'apertura della pagina non si annuncia niente');

    centro.apri();
    assert.equal(centro.stato.textContent, 'Caricamento delle notifiche…');
    assert.equal(centro.elenco.getAttribute('aria-busy'), 'true');
    await attendi();
    assert.equal(centro.elenco.children.length, 20);
    assert.equal(centro.elenco.getAttribute('aria-busy'), null);
    assert.equal(centro.stato.textContent, '');
    assert.equal(centro.altre.hidden, false);
    assert.equal(centro.tutte.hidden, false);
    assert.equal(centro.elenco.children[0].dataset.letta, 'false');
    assert.equal(centro.elenco.children[3].dataset.letta, 'true');

    centro.altre.dispatchEvent({ type: 'click' });
    assert.equal(centro.altre.getAttribute('aria-disabled'), 'true');
    centro.altre.dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(letture(server, API_NOTIFICHE + '?pagina=1').length, 1, 'un secondo clic durante la lettura non ne fa un\'altra');
    assert.equal(centro.elenco.children.length, 25);
    assert.equal(centro.altre.hidden, true);
    assert.equal(centro.altre.getAttribute('aria-disabled'), null);
    assert.equal(centro.documento.activeElement, centro.collegamenti()[20], 'il focus va alla prima notifica aggiunta');
});

test('i filtri rileggono l\'elenco: «Segna tutte» compare solo se il filtro ha non lette e l\'elenco vuoto lo dice', async t => {
    const server = serverFinto([notifica(1), notifica(2, { letta: true, ...DISPONIBILITA })]);
    const centro = montaCentro(t, server);
    centro.apri();
    await attendi();
    assert.equal(centro.tutte.hidden, false);

    centro.scegli('disponibilita');
    await attendi();
    assert.equal(centro.elenco.children.length, 1);
    assert.equal(centro.collegamenti()[0].href, '/richieste/contatti/' + CONTATTO);
    assert.equal(centro.tutte.hidden, true, 'in Disponibilità non ci sono non lette');

    centro.solo.checked = true;
    centro.solo.dispatchEvent({ type: 'change' });
    await attendi();
    assert.equal(centro.elenco.children.length, 0);
    assert.equal(centro.stato.textContent, 'Nessuna notifica non letta in Disponibilità.');
    assert.equal(centro.annuncio.textContent, 'Nessuna notifica non letta in Disponibilità.');
    assert.ok(letture(server, API_NOTIFICHE + '?pagina=0&dimensione=20&categoria=disponibilita&nonLette=true').length);
});

test('se i filtri cambiano in fretta conta solo l\'ultima lettura', async t => {
    const server = serverFinto([notifica(1), notifica(2, DISPONIBILITA)]);
    const centro = montaCentro(t, server);
    await attendi();
    let rilascia;
    server.stato.trattieni = new Promise(fine => { rilascia = fine; });
    centro.scegli('richieste');
    await setImmediate();
    server.stato.trattieni = null;
    centro.scegli('disponibilita');
    await attendi();
    rilascia();
    await attendi();
    assert.equal(centro.elenco.children.length, 1);
    assert.equal(centro.collegamenti()[0].href, '/richieste/contatti/' + CONTATTO, 'la lettura più vecchia arrivata dopo non vale');
});

test('«Segna come letta» registra la lettura, aggiorna il contatore e lascia il focus sulla notifica', async t => {
    const server = serverFinto([notifica(1), notifica(2), notifica(3)]);
    const centro = montaCentro(t, server);
    centro.apri();
    await attendi();
    const [prima, seconda, terza] = centro.elenco.children;

    prima.querySelector('button').dispatchEvent({ type: 'click' });
    await attendi();
    assert.ok(server.chiamate.some(([metodo, url]) => metodo === 'POST' && url === API_NOTIFICHE + '/n1/lettura'));
    assert.equal(prima.dataset.letta, 'true');
    assert.equal(prima.querySelector('button'), null);
    assert.equal(prima.querySelector('.sr-only'), null);
    assert.equal(centro.documento.activeElement, prima.querySelector('a'));
    assert.equal(centro.contatore.textContent, '2');

    server.stato.guasto = new TypeError('Failed to fetch');
    const pulsante = seconda.querySelector('button');
    pulsante.dispatchEvent({ type: 'click' });
    pulsante.dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(server.chiamate.filter(([, url]) => url === API_NOTIFICHE + '/n2/lettura').length, 1,
        'durante la lettura il pulsante non ne fa partire un\'altra');
    assert.equal(seconda.dataset.letta, 'false');
    assert.equal(pulsante.getAttribute('aria-disabled'), null);
    assert.equal(centro.annuncio.textContent, 'Notifica non segnata come letta. Controlla la connessione e riprova.');

    server.stato.guasto = null;
    server.stato.nonTrovata = true;
    terza.querySelector('button').dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(terza.dataset.letta, 'true', 'una notifica che non c\'è più non resta da leggere');
});

test('«Segna tutte come lette» segna quelle del filtro fino alla più recente mostrata e lo annuncia', async t => {
    const server = serverFinto([notifica(1), notifica(2), notifica(3, COMUNICAZIONE)]);
    const centro = montaCentro(t, server);
    centro.apri();
    await attendi();
    centro.scegli('richieste');
    await attendi();

    centro.documento.activeElement = null;
    centro.tutte.dispatchEvent({ type: 'click' });
    await attendi();
    const [, url] = server.chiamate.find(([metodo, indirizzo]) => metodo === 'POST' && indirizzo.startsWith(API_NOTIFICHE + '/lettura'));
    const parametri = new URL(url, 'http://picus.test').searchParams;
    assert.equal(parametri.get('categoria'), 'richieste');
    assert.equal(parametri.get('fino'), notifica(1).registrataIl);
    assert.equal(centro.annuncio.textContent, '2 notifiche segnate come lette.');
    assert.equal(centro.contatore.textContent, '1', 'resta da leggere la comunicazione');
    assert.ok(centro.elenco.children.every(voce => voce.dataset.letta === 'true'));
    assert.equal(centro.tutte.hidden, true);
    assert.equal(centro.documento.activeElement, centro.titolo, 'il focus perso torna al titolo del pannello');

    centro.scegli('');
    await attendi();
    server.stato.guasto = new TypeError('Failed to fetch');
    centro.tutte.dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(centro.annuncio.textContent, 'Notifiche non segnate come lette. Controlla la connessione e riprova.');
});

test('aprire una notifica non letta la segna prima di cambiare pagina; un clic con un tasto la lascia al browser', async t => {
    t.mock.method(console, 'warn', () => {});
    const server = serverFinto([notifica(1), notifica(2, { letta: true }), notifica(3, COMUNICAZIONE)]);
    const centro = montaCentro(t, server);
    centro.apri();
    await attendi();
    const [nuova, letta, comunicazione] = centro.collegamenti();
    let impediti = 0;
    const clic = (collegamento, tasti = {}) =>
        collegamento.dispatchEvent({ type: 'click', button: 0, preventDefault: () => { impediti++; }, ...tasti });

    clic(nuova, { ctrlKey: true });
    clic(nuova, { button: 1 });
    clic(letta);
    assert.equal(impediti, 0);
    clic(nuova);
    assert.equal(impediti, 1);
    await attendi();
    assert.ok(server.chiamate.some(([metodo, url]) => metodo === 'POST' && url === API_NOTIFICHE + '/n1/lettura'));
    assert.deepEqual(centro.visitate, [`/richieste/${RICHIESTA}?da=mie`]);

    server.stato.guasto = new TypeError('Failed to fetch');
    clic(comunicazione);
    await attendi();
    assert.equal(centro.visitate.at(-1), '/opt/dashboard?comunicazione=c1#comunicazioni',
        'la pagina si apre anche se la lettura non arriva');
    assert.equal(console.warn.mock.callCount(), 1);
});

test('se l\'elenco non arriva il pannello lo dice in italiano e «Riprova» lo rilegge', async t => {
    t.mock.method(console, 'warn', () => {});
    const server = serverFinto([notifica(1)]);
    const centro = montaCentro(t, server);
    await attendi();
    server.stato.guasto = new TypeError('Failed to fetch');
    centro.apri();
    await attendi();
    assert.equal(centro.stato.textContent, 'Non è stato possibile caricare le notifiche. Controlla la connessione e riprova.');
    assert.equal(centro.annuncio.textContent, centro.stato.textContent);
    assert.equal(centro.riprova.hidden, false);
    assert.equal(centro.elenco.getAttribute('aria-busy'), null);

    server.stato.guasto = null;
    centro.riprova.dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(centro.elenco.children.length, 1);
    assert.equal(centro.riprova.hidden, true);
    assert.equal(centro.stato.textContent, '');
});

test('il contatore annuncia le nuove notifiche e si rilegge al ritorno sulla scheda e dopo una conferma di ricezione', async t => {
    const server = serverFinto([notifica(1)]);
    const centro = montaCentro(t, server);
    await attendi();
    server.stato.notifiche.unshift(notifica(0), notifica(-1));
    centro.documento.dispatchEvent(new Event('visibilitychange'));
    await attendi();
    assert.equal(centro.contatore.textContent, '3');
    assert.equal(centro.annuncio.textContent, 'Hai 2 nuove notifiche.');

    server.stato.notifiche.push(notifica(5));
    centro.documento.dispatchEvent(new Event('comunicazioni:ricezione-confermata'));
    await attendi();
    assert.equal(centro.annuncio.textContent, 'Hai 1 nuova notifica.');
    assert.equal(letture(server, API_NOTIFICHE + '?').length, 0, 'a pannello chiuso l\'elenco non si legge');

    centro.apri();
    await attendi();
    centro.documento.dispatchEvent(new Event('visibilitychange'));
    await attendi();
    assert.equal(letture(server, API_NOTIFICHE + '?').length, 2, 'a pannello aperto si rilegge anche l\'elenco');
    centro.chiudi();
    centro.documento.dispatchEvent(new Event('visibilitychange'));
    await attendi();
    assert.equal(letture(server, API_NOTIFICHE + '?').length, 2);
});

test('con «Solo non lette» una notifica letta esce e le pagine mostrate si rileggono, così nessuna resta irraggiungibile', async t => {
    const server = serverFinto(Array.from({ length: 21 }, (_, numero) => notifica(numero)));
    const centro = montaCentro(t, server);
    centro.solo.checked = true;
    centro.apri();
    await attendi();
    assert.equal(centro.elenco.children.length, 20);
    assert.equal(centro.altre.hidden, false);

    centro.elenco.children[0].querySelector('button').dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(centro.elenco.children.length, 20);
    assert.ok(centro.elenco.children.every(voce => voce.dataset.letta === 'false'));
    assert.equal(centro.collegamenti().at(-1).textContent.startsWith('Richiesta rifiutata'), true);
    assert.ok(!centro.elenco.children.some(voce => voce.querySelector('time').dateTime === notifica(0).registrataIl),
        'la notifica letta non è più nel filtro');
    assert.ok(centro.elenco.children.some(voce => voce.querySelector('time').dateTime === notifica(20).registrataIl),
        'la ventunesima è raggiungibile');
    assert.equal(centro.altre.hidden, true, 'non ci sono altre pagine da chiedere');
    assert.equal(centro.documento.activeElement, centro.collegamenti()[0], 'il focus va alla notifica che ha preso il posto');
    assert.equal(centro.annuncio.textContent, 'Notifica segnata come letta.');

    // Con due pagine mostrate si rileggono entrambe, una dopo l'altra.
    server.stato.notifiche.push(...Array.from({ length: 30 }, (_, numero) => notifica(30 + numero)));
    centro.apri();
    await attendi();
    centro.altre.dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(centro.elenco.children.length, 40);
    const prima = server.chiamate.length;
    centro.elenco.children[39].querySelector('button').dispatchEvent({ type: 'click' });
    await attendi();
    assert.deepEqual(server.chiamate.slice(prima).filter(([metodo]) => metodo === 'GET').map(([, url]) => url).filter(url => url.includes('pagina')),
        [API_NOTIFICHE + '?pagina=0&dimensione=20&nonLette=true', API_NOTIFICHE + '?pagina=1&dimensione=20&nonLette=true']);
    assert.equal(centro.elenco.children.length, 40);
    assert.equal(centro.documento.activeElement, centro.collegamenti()[39]);
    assert.equal(centro.altre.hidden, false, 'resta da caricare la terza pagina');

    // L'ultima non letta: l'elenco si svuota e il focus torna al titolo.
    server.stato.notifiche.forEach(voce => { voce.lettaIl = '2026-12-06T17:00:00.000Z'; });
    server.stato.notifiche.push(notifica(99));
    centro.apri();
    await attendi();
    centro.elenco.children[0].querySelector('button').dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(centro.elenco.children.length, 0);
    assert.equal(centro.stato.textContent, 'Nessuna notifica non letta.');
    assert.equal(centro.documento.activeElement, centro.titolo);
});

test('se la rilettura dopo una lettura non arriva, l\'elenco si svuota e il focus va a «Riprova»', async t => {
    t.mock.method(console, 'warn', () => {});
    const server = serverFinto([notifica(1), notifica(2)]);
    const centro = montaCentro(t, server);
    centro.solo.checked = true;
    centro.apri();
    await attendi();
    const pulsante = centro.elenco.children[0].querySelector('button');
    pulsante.focus();
    server.stato.elencoGuasto = new TypeError('Failed to fetch');
    pulsante.dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(centro.elenco.children.length, 0);
    assert.equal(centro.riprova.hidden, false);
    assert.equal(centro.documento.activeElement, centro.riprova);
});

test('«Segna tutte» resta fermo mentre il filtro cambia e dopo un errore, e segna solo l\'elenco mostrato', async t => {
    t.mock.method(console, 'warn', () => {});
    const server = serverFinto([notifica(1), notifica(2, COMUNICAZIONE), notifica(3, { ...COMUNICAZIONE, comunicazioneId: 'c2' })]);
    const centro = montaCentro(t, server);
    centro.apri();
    await attendi();
    assert.equal(centro.tutte.hidden, false);
    assert.equal(centro.tutte.getAttribute('aria-disabled'), null);

    let rilascia;
    server.stato.trattieni = new Promise(fine => { rilascia = fine; });
    centro.scegli('comunicazioni');
    await attendi();
    assert.equal(centro.tutte.getAttribute('aria-disabled'), 'true', 'l\'elenco di «Comunicazioni» non è ancora arrivato');
    assert.equal(centro.altre.getAttribute('aria-disabled'), 'true');
    centro.tutte.dispatchEvent({ type: 'click' });
    await attendi();
    assert.ok(!server.chiamate.some(([metodo]) => metodo === 'POST'), 'nessuna lettura con il filtro di un altro elenco');

    server.stato.guasto = new TypeError('Failed to fetch');
    rilascia();
    await attendi();
    assert.equal(centro.elenco.children.length, 0, 'dopo l\'errore non resta l\'elenco di «Tutte»');
    assert.equal(centro.tutte.getAttribute('aria-disabled'), 'true');
    assert.equal(centro.tutte.hidden, true);
    centro.tutte.dispatchEvent({ type: 'click' });
    await attendi();
    assert.ok(!server.chiamate.some(([metodo]) => metodo === 'POST'));

    server.stato.guasto = null;
    server.stato.trattieni = null;
    centro.riprova.dispatchEvent({ type: 'click' });
    await attendi();
    assert.equal(centro.tutte.getAttribute('aria-disabled'), null);
    centro.tutte.dispatchEvent({ type: 'click' });
    centro.tutte.dispatchEvent({ type: 'click' });
    await attendi();
    const posta = server.chiamate.filter(([metodo]) => metodo === 'POST');
    assert.equal(posta.length, 1, 'un secondo clic durante la lettura non ne fa partire un\'altra');
    const parametri = new URL(posta[0][1], 'http://picus.test').searchParams;
    assert.equal(parametri.get('categoria'), 'comunicazioni');
    assert.equal(parametri.get('fino'), notifica(2).registrataIl, 'il limite è la più recente dell\'elenco mostrato');
});

test('«Mostra altre» non ripete le notifiche già mostrate quando ne arrivano di nuove in cima', async t => {
    const server = serverFinto(Array.from({ length: 25 }, (_, numero) => notifica(numero)));
    const centro = montaCentro(t, server);
    centro.apri();
    await attendi();
    server.stato.notifiche.unshift(notifica(-1), notifica(-2));
    centro.altre.dispatchEvent({ type: 'click' });
    await attendi();
    const orari = centro.elenco.children.map(voce => voce.querySelector('time').dateTime);
    assert.equal(new Set(orari).size, orari.length);
    assert.equal(orari.length, 25);
    assert.equal(centro.altre.hidden, true);
});

/** Dashboard di chi riceve: elenco delle comunicazioni con il DOM finto e fetch finta. */
function montaComunicazioni(t, pagina, singole = {}) {
    const creaNodo = tag => {
        const nodo = new NodoFinto(tag);
        nodo.click = () => nodo.dispatchEvent({ type: 'click' });
        nodo.classList.replace = (vecchia, nuova) => {
            nodo.classList.remove(vecchia);
            nodo.classList.add(nuova);
        };
        return nodo;
    };
    const documento = { activeElement: null, createElement: creaNodo, createElementNS: (_, tag) => creaNodo(tag) };
    const opzione = function (testo, valore) { return Object.assign(creaNodo('option'), { textContent: testo, value: valore }); };
    for (const [nome, valore] of Object.entries({ document: documento, Option: opzione })) {
        const precedente = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => precedente ? Object.defineProperty(globalThis, nome, precedente) : delete globalThis[nome]);
    }
    const chieste = [];
    t.mock.method(globalThis, 'fetch', async url => {
        chieste.push(url);
        if (url.startsWith('/api/comunicazioni/ricevute?')) return Response.json(pagina);
        const id = decodeURIComponent(url.slice('/api/comunicazioni/'.length));
        return id in singole ? Response.json(singole[id]) : new Response(null, { status: 404 });
    });
    const contenitore = new NodoFinto('div', { id: 'messaggi' });
    const elenco = new ElencoComunicazioni(contenitore, { banco: false });
    return { documento, chieste, elenco };
}

const messaggio = (id, titolo) => ({
    id, titolo, contenuto: 'Testo sintetico', inviataIl: '2026-12-06T10:00:00Z', destinatariTipo: 'TUTTE_LE_OPT',
    destinatari: 2, allegati: [], dettagliAllegati: [], confermataIl: null
});

test('la comunicazione di una notifica si apre nell\'elenco con il focus, senza confermarne la ricezione', async t => {
    const { documento, chieste, elenco } = montaComunicazioni(t,
        { elementi: [messaggio('m1', 'Prima'), messaggio('m2', 'Seconda')], pagina: 0, dimensione: 20, totale: 2 });
    elenco.apriAlCaricamento('m2');
    await elenco.carica();
    const scheda = elenco.voci.children[1];
    assert.equal(scheda.getAttribute('data-comunicazione'), 'm2');
    assert.equal(scheda.querySelector('.message-details').hidden, false);
    const interruttore = scheda.querySelector('.riga-toggle');
    assert.equal(interruttore.getAttribute('aria-expanded'), 'true');
    assert.equal(documento.activeElement, interruttore);
    assert.equal(scheda.querySelector('.message-actions button').textContent, 'Confermo la ricezione');
    assert.ok(!chieste.some(url => url.includes('/ricezione')), 'aprirla non conferma la ricezione');
    assert.equal(elenco.voci.children[0].querySelector('.message-details').hidden, true);

    await elenco.carica();
    assert.equal(elenco.voci.children[1].querySelector('.message-details').hidden, true, 'si apre una volta sola');
});

test('una comunicazione fuori dalla pagina si legge da sola e va in cima; se non c\'è lo dice', async t => {
    const pagina = { elementi: [messaggio('m1', 'Recente')], pagina: 0, dimensione: 20, totale: 30 };
    const { documento, chieste, elenco } = montaComunicazioni(t, pagina, { vecchia: messaggio('vecchia', 'Promemoria') });
    elenco.apriAlCaricamento('vecchia');
    await elenco.carica();
    assert.ok(chieste.includes('/api/comunicazioni/vecchia'));
    const [scheda] = elenco.voci.children;
    assert.equal(scheda.getAttribute('data-comunicazione'), 'vecchia');
    assert.equal(documento.activeElement, scheda.querySelector('.riga-toggle'));
    assert.equal(elenco.voci.children.length, 2);

    elenco.apriAlCaricamento('sparita');
    await elenco.carica();
    assert.equal(elenco.voci.children[0].textContent,
        'Non è stato possibile aprire la comunicazione della notifica. La risorsa richiesta non è disponibile.');
});

test('l\'indirizzo della notifica si legge una volta e poi si toglie dalla barra', () => {
    const sostituiti = [];
    const finestra = {
        location: { href: 'https://picus.test/opt/dashboard?comunicazione=c%201&x=1#comunicazioni' },
        history: { state: { a: 1 }, replaceState: (stato, _, url) => sostituiti.push([stato, url]) }
    };
    assert.equal(comunicazioneDaAprire(finestra), 'c 1');
    assert.deepEqual(sostituiti, [[{ a: 1 }, '/opt/dashboard?x=1#comunicazioni']]);
    finestra.location.href = 'https://picus.test/opt/dashboard#comunicazioni';
    assert.equal(comunicazioneDaAprire(finestra), null);
    assert.equal(sostituiti.length, 1);
});

test('una pagina senza campanella resta com\'è, anche all\'avvio del modulo', async t => {
    const precedenti = ['document', 'window'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]);
    Object.defineProperty(globalThis, 'document', { value: { getElementById: () => null }, configurable: true });
    Object.defineProperty(globalThis, 'window', { value: {}, configurable: true });
    t.after(() => {
        for (const [nome, descrittore] of precedenti) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    assert.equal(collegaCentroNotifiche(), null);
    await import('../../main/resources/static/js/avvio-centro-notifiche.js');
});
