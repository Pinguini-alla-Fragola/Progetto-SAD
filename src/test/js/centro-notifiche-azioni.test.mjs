/**
 * Notifiche delle azioni preparate dagli assistenti AI nel centro notifiche: titolo, dettaglio e scadenza; in attesa
 * «Conferma» e «Annulla» (o «Completa e conferma»); dopo la scelta o la scadenza la stessa riga si aggiorna, senza
 * pulsanti, e il contatore della campanella si rilegge.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiChe, attendiGiri, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { FlussoFinto } from './supporto/flusso-finto.mjs';
import { ACCORPAMENTO, creaAggiornamenti } from '../../main/resources/static/js/aggiornamenti.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { EVENTO_AZIONI_ASSISTENTI } from '../../main/resources/static/js/eventi-area.js';
import {
    API_NOTIFICHE, collegaCentroNotifiche, dettaglioNotifica, indirizzoNotifica, rigaNotifica, statoAzione, testoVuoto,
    titoloNotifica
} from '../../main/resources/static/js/centro-notifiche.js';

const ADESSO = Date.parse('2026-12-14T17:20:00Z');

class Nodo extends NodoFinto {
    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }
}

const notifica = (azione = {}, campi = {}) => ({
    id: 'n1', tipo: 'AZIONE_ASSISTENTE', registrataIl: '2026-12-14T17:14:00Z', lettaIl: null, ...campi,
    azione: {
        id: 'a1', tipo: 'rispondi_disponibilita', etichetta: 'Rispondere «Disponibile»',
        riepilogo: 'Richiesta R-0001 · Misura di prova', assistente: 'Assistente Esempio',
        scadeIl: '2026-12-14T17:24:00Z', esito: null, completa: false, ...azione
    }
});

function documentoFinto(t) {
    const documento = conEventi({
        createElement: tag => new Nodo(tag),
        createElementNS: (_, tag) => new Nodo(tag),
        createTextNode: testo => String(testo),
        body: new Nodo('body'),
        activeElement: null
    });
    sostituisciGlobali(t, { document: documento });
    return documento;
}

const contesto = (campi = {}) => ({ area: 'opt', comuni: new Map(), apri() {}, segna() {}, adesso: () => ADESSO, ...campi });
const pulsanteDi = (voce, testo) => voce.querySelectorAll('button').find(b => b.textContent === testo);

test('titolo, dettaglio e indirizzo della notifica di un’azione, per come è andata', () => {
    assert.equal(statoAzione(notifica().azione, ADESSO), 'attesa');
    assert.equal(titoloNotifica(notifica(), ADESSO), 'Da confermare: rispondere «Disponibile»');
    assert.equal(titoloNotifica(notifica({ esito: 'ESEGUITA' }), ADESSO), 'Fatto: rispondere «Disponibile»');
    assert.equal(titoloNotifica(notifica({ esito: 'NON_RIUSCITA' }), ADESSO), 'Non riuscita: rispondere «Disponibile»');
    assert.equal(titoloNotifica(notifica({ esito: 'ANNULLATA' }), ADESSO), 'Annullata: non è cambiato nulla');
    assert.equal(titoloNotifica(notifica({ scadeIl: '2026-12-14T17:00:00Z' }), ADESSO), 'Scaduta: non è partita');
    assert.equal(dettaglioNotifica(notifica()), 'Richiesta R-0001 · Misura di prova. Preparata da Assistente Esempio.');
    assert.equal(dettaglioNotifica(notifica({ riepilogo: 'Richiesta R-0001.' })), 'Richiesta R-0001. Preparata da Assistente Esempio.');
    assert.equal(indirizzoNotifica(notifica(), 'opt'), '/assistenti/azioni/a1');
    assert.equal(testoVuoto({ categoria: 'da_confermare', etichetta: 'Da confermare' }), 'Nessuna azione da confermare.');
});

test('in attesa: tinta dell’assistente, scadenza, «Conferma» e «Annulla»', t => {
    documentoFinto(t);
    const voce = rigaNotifica(notifica(), contesto());
    assert.equal(voce.classList.contains('notifica-assistente'), true);
    assert.equal(voce.dataset.letta, 'false');
    assert.equal(voce.querySelector('.notifica-titolo').textContent, 'Da confermare: rispondere «Disponibile», non letta');
    assert.equal(voce.querySelector('.notifica-scade').textContent, 'scade alle 18:24');
    assert.ok(pulsanteDi(voce, 'Conferma'));
    assert.ok(pulsanteDi(voce, 'Annulla'));
    assert.equal(voce.querySelector('.notifica-leggi'), null);
});

test('in attesa e da completare: solo «Completa e conferma», che apre la pagina dell’azione', t => {
    documentoFinto(t);
    const voce = rigaNotifica(notifica({ tipo: 'proponi_appuntamento', completa: true }), contesto());
    assert.equal(voce.querySelectorAll('button').length, 0);
    const [, completa] = voce.querySelectorAll('a');
    assert.equal(completa.textContent, 'Completa e conferma');
    assert.equal(completa.href, '/assistenti/azioni/a1');
});

test('conclusa o scaduta: niente pulsanti né scadenza, e non conta tra le non lette', t => {
    documentoFinto(t);
    for (const [azione, titolo] of [[{ esito: 'ESEGUITA' }, 'Fatto: rispondere «Disponibile»'],
        [{ scadeIl: '2026-12-14T17:00:00Z' }, 'Scaduta: non è partita']]) {
        const voce = rigaNotifica(notifica(azione), contesto());
        assert.equal(voce.querySelector('.notifica-titolo').textContent, titolo);
        assert.equal(voce.querySelectorAll('button').length, 0);
        assert.equal(voce.querySelector('.notifica-scade'), null);
        assert.equal(voce.classList.contains('notifica-assistente'), false);
        assert.equal(voce.dataset.letta, 'true');
    }
});

/** Il centro notifiche collegato a una pagina finta, con il server simulato. */
function centro(t, { elementi, risposte = {}, area = 'opt', documento = documentoFinto(t), segui = () => () => {} }) {
    const nodo = (tag, attributi = {}) => {
        const creato = new Nodo(tag);
        for (const [nome, valore] of Object.entries(attributi)) creato.setAttribute(nome, valore);
        return creato;
    };
    const pannello = nodo('div', { id: 'centro-notifiche' });
    pannello.id = 'centro-notifiche';
    pannello.dataset.area = area;
    pannello.hidePopover = t.mock.fn();
    pannello.ownerDocument = { querySelector: () => null };
    const filtri = nodo('fieldset', { 'data-filtri': '' });
    const radio = Object.assign(nodo('input'), { value: '', checked: true });
    filtri.append(radio);
    const parti = ['data-tutte-lette', 'data-solo-non-lette', 'data-stato-notifiche', 'data-riprova',
        'data-elenco-notifiche', 'data-altre-notifiche'].map(attributo => nodo(attributo.includes('elenco') ? 'ol' : 'button',
        { [attributo]: '' }));
    pannello.append(filtri, ...parti);
    const campanella = nodo('button', { 'data-campanella': '' });
    const contatore = nodo('span', { 'data-contatore': '' });
    const annuncio = nodo('p', { 'data-annuncio-notifiche': '' });
    const titolo = nodo('h2');
    Object.assign(documento, {
        getElementById: id => ({ 'centro-notifiche': pannello, 'centro-notifiche-titolo': titolo })[id] ?? null,
        querySelector: selettore => ({ '[data-campanella]': campanella, '[data-campanella] [data-contatore]': contatore,
            '[data-annuncio-notifiche]': annuncio })[selettore] ?? null
    });
    const eventi = [];
    documento.addEventListener(EVENTO_AZIONI_ASSISTENTI, () => eventi.push(EVENTO_AZIONI_ASSISTENTI));
    const chiamate = [];
    const destinazioni = [];
    const finestra = Object.assign(new EventTarget(), {
        navigation: new EventTarget(),
        location: { assign: indirizzo => destinazioni.push(indirizzo) }
    });
    let nonLette = 1;
    let adesso = ADESSO;
    const centroCollegato = collegaCentroNotifiche(documento, {
        finestra,
        segui,
        adesso: () => adesso,
        leggi: async (url, opzioni = {}) => {
            chiamate.push({ url, metodo: opzioni.method ?? 'GET' });
            if (url === `${API_NOTIFICHE}/non-lette`) return { nonLette };
            if (url.startsWith(`${API_NOTIFICHE}?`)) {
                const [pagina, dimensione] = ['pagina', 'dimensione'].map(nome => Number(new URLSearchParams(url.split('?')[1]).get(nome)));
                const righe = elementi.slice(pagina * dimensione, (pagina + 1) * dimensione);
                return { elementi: structuredClone(righe), totale: elementi.length };
            }
            const risposta = risposte[url];
            if (risposta instanceof Error) throw risposta;
            return risposta ?? null;
        }
    });
    const elenco = pannello.querySelector('[data-elenco-notifiche]');
    return {
        centro: centroCollegato, elenco, annuncio, chiamate, destinazioni, eventi, finestra, pannello,
        campanella, contatore, titolo,
        imposta: ({ letti, ora }) => {
            if (letti !== undefined) nonLette = letti;
            if (ora !== undefined) adesso = ora;
        },
        apri: async () => {
            await pannello.dispatch('toggle', { newState: 'open' });
            await attendiGiri(5);
        },
        clic: async pulsante => {
            await pulsante.dispatch('click', { target: pulsante });
            await attendiGiri(5);
        }
    };
}

test('«Conferma» dalla notifica: la riga diventa «Fatto», il contatore si rilegge e la scheda lo sa', async t => {
    const c = centro(t, { elementi: [notifica()], risposte: {
        '/api/assistenti/azioni/a1/conferma': { esito: 'ESEGUITA', messaggio: 'Risposta inviata al Banco.' } } });
    await c.apri();
    const [voce] = c.elenco.children;
    c.imposta({ letti: 0 });

    await c.clic(pulsanteDi(voce, 'Conferma'));
    assert.ok(c.chiamate.some(({ url, metodo }) => url === '/api/assistenti/azioni/a1/conferma' && metodo === 'POST'));
    assert.equal(c.elenco.children[0], voce, 'la stessa riga, ridisegnata');
    assert.equal(voce.querySelector('.notifica-titolo').textContent, 'Fatto: rispondere «Disponibile»');
    assert.equal(voce.querySelectorAll('button').length, 0);
    assert.equal(voce.dataset.letta, 'true');
    assert.equal(c.annuncio.textContent, 'Risposta inviata al Banco.');
    assert.equal(c.chiamate.at(-1).url, `${API_NOTIFICHE}/non-lette`);
    assert.equal(c.centro.nonLette, 0);
    assert.deepEqual(c.eventi, [EVENTO_AZIONI_ASSISTENTI]);
});

for (const secondo of ['Conferma', 'Annulla']) {
    test('#611 · durante la conferma in corso il secondo comando «' + secondo + '» non parte', async t => {
        const attesa = rispostaInSospeso();
        const url = '/api/assistenti/azioni/a1/conferma';
        const c = centro(t, { elementi: [notifica()], risposte: { [url]: attesa.risposta } });
        await c.apri();
        const [voce] = c.elenco.children;

        const primaScelta = c.clic(pulsanteDi(voce, 'Conferma'));
        const altraScelta = c.clic(pulsanteDi(voce, secondo));
        assert.deepEqual(c.eventi, [], 'nessun esito annunciato prima della risposta');
        attesa.consegna({ esito: 'ESEGUITA', messaggio: 'Risposta inviata al Banco.' });
        await Promise.all([primaScelta, altraScelta]);

        assert.deepEqual(c.chiamate.filter(c => c.metodo === 'POST'), [{ url, metodo: 'POST' }],
            'parte solo la prima scelta');
        assert.equal(voce.dataset.azione, 'ESEGUITA', 'esito mostrato sulla riga');
        assert.deepEqual(c.eventi, [EVENTO_AZIONI_ASSISTENTI], 'un solo aggiornamento della scheda');
    });
}

test('«Annulla» dalla notifica: «Annullata: non è cambiato nulla»', async t => {
    const c = centro(t, { elementi: [notifica()], risposte: {
        '/api/assistenti/azioni/a1/annullamento': { esito: 'ANNULLATA', messaggio: 'Annullata.' } } });
    await c.apri();
    const [voce] = c.elenco.children;

    await c.clic(pulsanteDi(voce, 'Annulla'));
    assert.equal(voce.querySelector('.notifica-titolo').textContent, 'Annullata: non è cambiato nulla');
    assert.equal(c.annuncio.textContent, 'Annullata: non è cambiato nulla.');
});

test('un’azione che non si può più confermare: si annuncia il motivo e l’elenco si rilegge', async t => {
    const c = centro(t, { elementi: [notifica()], risposte: {
        '/api/assistenti/azioni/a1/conferma': new ErroreHttp(409, { esito: 'NON_CONFERMABILE', messaggio: 'L’azione è già conclusa.' }) } });
    await c.apri();
    const letture = c.chiamate.filter(({ url }) => url.startsWith(`${API_NOTIFICHE}?`)).length;

    await c.clic(pulsanteDi(c.elenco.children[0], 'Conferma'));
    assert.equal(c.annuncio.textContent, 'L’azione è già conclusa.');
    assert.equal(c.chiamate.filter(({ url }) => url.startsWith(`${API_NOTIFICHE}?`)).length, letture + 1);
});

test('senza rete i pulsanti restano e si annuncia che la scelta non è registrata', async t => {
    const c = centro(t, { elementi: [notifica()], risposte: {
        '/api/assistenti/azioni/a1/conferma': new TypeError('Failed to fetch') } });
    await c.apri();
    const [voce] = c.elenco.children;

    await c.clic(pulsanteDi(voce, 'Conferma'));
    assert.match(c.annuncio.textContent, /^Scelta non registrata\./);
    assert.equal(pulsanteDi(voce, 'Conferma').hasAttribute('aria-disabled'), false);
    assert.deepEqual(c.eventi, []);
});

test('alla scadenza la riga diventa «Scaduta» senza pulsanti e il contatore si rilegge', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const c = centro(t, { elementi: [notifica({ scadeIl: new Date(ADESSO + 20).toISOString() })] });
    await c.apri();
    const [voce] = c.elenco.children;
    assert.ok(pulsanteDi(voce, 'Conferma'));
    const primaDellaScadenza = contatori(c).length;

    c.imposta({ ora: ADESSO + 60_000 });
    t.mock.timers.tick(60_000);
    await attendiGiri(3);
    assert.equal(voce.querySelector('.notifica-titolo').textContent, 'Scaduta: non è partita');
    assert.equal(voce.querySelectorAll('button').length, 0);
    assert.equal(contatori(c).length, primaDellaScadenza + 1);
});

/** Notifica ordinaria non letta, senza azione: il collegamento apre la richiesta. */
const ordinaria = (campi = {}) => ({
    id: 'n1', tipo: 'RICHIESTA_RIFIUTATA', richiestaId: 'r1', registrataIl: '2026-12-14T17:14:00Z', lettaIl: null, ...campi
});

/** Clic sul collegamento della riga mostrata della notifica, con il pulsante principale salvo diversa indicazione. */
function clicSulCollegamento(c, campi = {}, id = 'n1') {
    const indice = c.centro.mostrate.findIndex(mostrata => mostrata.id === id);
    const collegamento = c.elenco.children[indice].querySelector('.notifica-apri');
    const evento = { button: 0, prevenuto: false, preventDefault() { this.prevenuto = true; }, ...campi };
    c.centro.apri(c.centro.mostrate[indice], collegamento, evento);
    return { collegamento, evento };
}

const URL_LETTURA = `${API_NOTIFICHE}/n1/lettura`;
const letture = c => c.chiamate.filter(({ url, metodo }) => url === URL_LETTURA && metodo === 'POST');
const contatori = c => c.chiamate.filter(({ url, metodo }) => url === API_NOTIFICHE + '/non-lette' && metodo === 'GET');

/** Flusso della pagina e centro notifiche reali, con eventi e tempi di consegna controllati. */
async function centroConFlusso(t, elementi) {
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const documento = documentoFinto(t);
    const flusso = new FlussoFinto();
    const aggiornamenti = creaAggiornamenti({ documento, apri: () => flusso });
    const c = centro(t, { elementi, documento, segui: aggiornamenti.iscrivi });
    aggiornamenti.avvia();
    flusso.invia('pronto');
    await attendiGiri();
    const aggiorna = async () => {
        t.mock.timers.tick(ACCORPAMENTO);
        await attendiGiri();
    };
    return { ...c, flusso, aggiorna };
}

test('#442 a pannello chiuso i segnali ravvicinati aggiornano solo la campanella una volta', async t => {
    const c = await centroConFlusso(t, [ordinaria()]);
    c.imposta({ letti: 2 });
    c.chiamate.length = 0;

    c.flusso.invia('notifiche');
    c.flusso.invia('notifiche');
    await c.aggiorna();

    assert.deepEqual(c.chiamate, [{ url: '/api/notifiche/non-lette', metodo: 'GET' }], 'nessuna lettura della lista');
    assert.equal(c.campanella.getAttribute('aria-label'), 'Notifiche, 2 non lette', 'contatore accessibile');
    assert.equal(c.annuncio.textContent, 'Hai 1 nuova notifica.', 'annuncia soltanto la differenza');
});

test('#442 dopo una perdita di rete il pannello ritrova il filtro e il focus sulla notifica spostata', async t => {
    const elementi = [ordinaria()];
    const c = await centroConFlusso(t, elementi);
    const soloNonLette = document.getElementById('centro-notifiche').querySelector('[data-solo-non-lette]');
    soloNonLette.checked = true;
    await c.apri();
    c.elenco.children[0].querySelector('.notifica-leggi').focus();
    c.chiamate.length = 0;
    c.flusso.errore(0);
    elementi.unshift(ordinaria({ id: 'n2', richiestaId: 'r2' }));
    c.imposta({ letti: 2 });

    c.flusso.invia('pronto');
    c.flusso.invia('notifiche');
    await c.aggiorna();

    const liste = c.chiamate.filter(({ url }) => url.startsWith(API_NOTIFICHE + '?'));
    assert.equal(liste.length, 1, 'una sola lettura a cavallo della riconnessione');
    assert.equal(new URLSearchParams(liste[0].url.split('?')[1]).get('nonLette'), 'true', 'filtro al server');
    assert.equal(c.contatore.textContent, '2', 'campanella riallineata');
    assert.deepEqual(c.elenco.querySelectorAll('.notifica-apri').map(a => a.href),
        ['/richieste/r2?da=mie', '/richieste/r1?da=mie'], 'nessun duplicato');
    assert.equal(document.activeElement, c.elenco.children[1].querySelector('.notifica-leggi'), 'stessa notifica');
});

test('#442 la notifica su cui era il focus esce dal filtro dopo la lettura altrove', async t => {
    const elementi = [ordinaria(), ordinaria({ id: 'n2', richiestaId: 'r2' })];
    const c = await centroConFlusso(t, elementi);
    c.imposta({ letti: 2 });
    document.getElementById('centro-notifiche').querySelector('[data-solo-non-lette]').checked = true;
    await c.apri();
    c.elenco.children[0].querySelector('.notifica-apri').focus();
    elementi.shift();
    c.imposta({ letti: 1 });

    c.flusso.invia('notifiche');
    await c.aggiorna();

    assert.equal(document.activeElement, c.titolo, 'il focus non passa alla prossima notifica per indice');
    assert.equal(c.elenco.children.length, 1, 'rimane solo la notifica non letta');
    assert.equal(c.contatore.textContent, '1', 'contatore aggiornato');
});

test('#686 due tocchi su «Segna come letta» producono una lettura, un aggiornamento e nessuna navigazione', async t => {
    const attesa = rispostaInSospeso();
    const c = centro(t, { elementi: [ordinaria()], risposte: { [URL_LETTURA]: attesa.risposta } });
    await c.apri();
    const [voce] = c.elenco.children;
    const pulsante = voce.querySelector('.notifica-leggi');
    c.chiamate.length = 0;

    const tocchi = [c.clic(pulsante), c.clic(pulsante)];
    assert.equal(contatori(c).length, 0, 'il contatore aspetta la conferma');
    c.imposta({ letti: 0 });
    attesa.consegna(null);
    await Promise.all(tocchi);

    assert.equal(letture(c).length, 1, 'una sola POST');
    assert.equal(contatori(c).length, 1, 'una sola GET dopo la conferma');
    assert.equal(c.contatore.hidden, true, 'nessuna notifica da leggere');
    assert.equal(voce.dataset.letta, 'true', 'lettura mostrata sulla riga');
    assert.equal(document.activeElement, voce.querySelector('.notifica-apri'), 'focus sul collegamento della riga');
    assert.deepEqual(c.destinazioni, [], 'la lettura dal pulsante non apre una pagina');
});

test('notifica non letta riaperta e toccata di nuovo mentre la lettura è in corso: una lettura e una pagina', async t => {
    const attesa = rispostaInSospeso();
    const c = centro(t, { elementi: [ordinaria()], risposte: { [URL_LETTURA]: attesa.risposta } });
    await c.apri();
    const { collegamento } = clicSulCollegamento(c);
    await attendiGiri();
    assert.equal(letture(c).length, 1);
    assert.deepEqual(c.destinazioni, [], 'la pagina si apre dopo la lettura');

    // La campanella si riapre prima della risposta: la riga è ridisegnata con dati nuovi e ancora non letta.
    await c.apri();
    const { evento } = clicSulCollegamento(c);
    await attendiGiri();
    assert.equal(evento.prevenuto, true, 'il secondo tocco non apre la pagina per conto suo');
    assert.equal(letture(c).length, 1, 'nessuna seconda lettura della stessa notifica');

    attesa.consegna(null);
    await attendiChe(() => c.destinazioni.length === 1, 'pagina aperta');
    await attendiGiri();
    assert.deepEqual(c.destinazioni, [collegamento.href]);
    assert.equal(letture(c).length, 1);
});

for (const [area, vista] of [['banco', 'coda'], ['opt', 'mie']]) {
    test('#720 · ' + area + ' mantiene la notifica sul dettaglio lento fino all’uscita', async t => {
        const c = centro(t, { area, elementi: [ordinaria({ richiestaId: 'r99' })] });
        await c.apri();
        clicSulCollegamento(c);
        await attendiChe(() => c.destinazioni.length === 1);
        assert.ok(c.centro.mostrate[0].lettaIl);
        assert.equal(c.pannello.hidePopover.mock.callCount(), 0);
        assert.equal(clicSulCollegamento(c).evento.prevenuto, true);
        assert.equal(clicSulCollegamento(c, { ctrlKey: true }).evento.prevenuto, false);
        assert.deepEqual(c.destinazioni, ['/richieste/r99?da=' + vista]);
        assert.equal(letture(c).length, 1);
        c.finestra.dispatchEvent(new Event('pagehide'));
        assert.equal(c.pannello.hidePopover.mock.callCount(), 1);
        c.finestra.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }));
        assert.equal(clicSulCollegamento(c).evento.prevenuto, false);
    });
}

test('#720 · annullare la navigazione permette il ritento senza un altro POST', async t => {
    const c = centro(t, { elementi: [ordinaria()] });
    const viaggio = new AbortController();
    c.finestra.location.assign = url => {
        c.destinazioni.push(url);
        c.finestra.navigation.dispatchEvent(Object.assign(new Event('navigate'), { signal: viaggio.signal }));
    };
    await c.apri();
    clicSulCollegamento(c);
    await attendiChe(() => c.destinazioni.length === 1);
    viaggio.abort();
    assert.equal(clicSulCollegamento(c).evento.prevenuto, false);
    assert.equal(letture(c).length, 1);
});

test('#720 · uscire prima del POST impedisce una navigazione tardiva al ritorno', async t => {
    const attesa = rispostaInSospeso();
    const c = centro(t, { elementi: [ordinaria()], risposte: { [URL_LETTURA]: attesa.risposta } });
    await c.apri();
    clicSulCollegamento(c);
    c.finestra.dispatchEvent(new Event('pagehide'));
    c.finestra.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }));
    attesa.consegna(null);
    await attendiGiri();
    assert.deepEqual(c.destinazioni, []);
    assert.equal(c.pannello.hidePopover.mock.callCount(), 1);
});

test('#720 · senza Navigation API chiudere la campanella permette di riaprire la notifica', async t => {
    const c = centro(t, { elementi: [ordinaria()] });
    delete c.finestra.navigation;
    await c.apri();
    clicSulCollegamento(c);
    await attendiChe(() => c.destinazioni.length === 1);
    assert.equal(clicSulCollegamento(c).evento.prevenuto, true);
    await c.pannello.dispatch('beforetoggle', { newState: 'closed' });
    assert.equal(clicSulCollegamento(c).evento.prevenuto, false);
});

test('dopo il ritorno dalla cache la stessa notifica si può aprire di nuovo, senza altre letture', async t => {
    const c = centro(t, { elementi: [ordinaria()], risposte: { [URL_LETTURA]: null } });
    await c.apri();
    clicSulCollegamento(c);
    await attendiChe(() => c.destinazioni.length === 1, 'prima apertura');
    c.finestra.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }));
    assert.ok(c.centro.mostrate[0].lettaIl, 'la data di lettura è sulla notifica mostrata');

    const { evento } = clicSulCollegamento(c);
    assert.equal(evento.prevenuto, false, 'una notifica letta segue il collegamento come sempre');
    assert.equal(letture(c).length, 1);
});

test('notifica già letta o clic con un tasto modificatore: il collegamento resta ordinario', async t => {
    for (const [elementi, campi] of [[[ordinaria({ lettaIl: '2026-12-14T17:15:00Z' })], {}],
        [[ordinaria()], { ctrlKey: true }], [[ordinaria()], { metaKey: true }], [[ordinaria()], { button: 1 }]]) {
        await t.test(JSON.stringify(campi), async st => {
            const c = centro(st, { elementi });
            await c.apri();
            const { evento } = clicSulCollegamento(c, campi);
            await attendiGiri();
            assert.equal(evento.prevenuto, false);
            assert.equal(letture(c).length, 0);
            assert.deepEqual(c.destinazioni, []);
        });
    }
});

test('#686 notifica rimossa (404): due tocchi aprono una pagina e aggiornano una volta la campanella', async t => {
    const c = centro(t, { elementi: [ordinaria()], risposte: { [URL_LETTURA]: new ErroreHttp(404, null) } });
    await c.apri();
    c.imposta({ letti: 0 });
    c.chiamate.length = 0;

    clicSulCollegamento(c);
    clicSulCollegamento(c);
    await attendiGiri();

    assert.deepEqual(c.destinazioni, ['/richieste/r1?da=mie'], 'una sola navigazione alla pratica');
    assert.equal(letture(c).length, 1, 'una sola POST della lettura');
    assert.equal(contatori(c).length, 1, 'una sola GET del contatore');
    assert.ok(c.centro.mostrate[0].lettaIl, 'la notifica rimossa non resta da leggere');
    assert.equal(c.contatore.hidden, true, 'campanella senza non lette');
});

for (const [nome, errore] of [['500', new ErroreHttp(500, null)], ['rete', new TypeError('Failed to fetch')]]) {
    test(`#686 errore di ${nome}: al rientro la notifica si può leggere di nuovo`, async t => {
        t.mock.method(console, 'warn', () => {});
        const risposte = { [URL_LETTURA]: errore };
        const c = centro(t, { elementi: [ordinaria()], risposte });
        await c.apri();
        c.chiamate.length = 0;

        clicSulCollegamento(c);
        clicSulCollegamento(c);
        await attendiGiri();

        assert.deepEqual(c.destinazioni, ['/richieste/r1?da=mie'], 'una pagina anche se la lettura non riesce');
        assert.equal(c.centro.mostrate[0].lettaIl, null, 'la lettura non è confermata');
        assert.equal(contatori(c).length, 0, 'nessuna GET del contatore dopo l’errore');
        assert.equal(c.contatore.textContent, '1', 'il numero non scende prima della conferma');

        c.finestra.dispatchEvent(new Event('pagehide'));
        c.finestra.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }));
        risposte[URL_LETTURA] = null;
        c.imposta({ letti: 0 });
        clicSulCollegamento(c);
        await attendiGiri();
        assert.equal(letture(c).length, 2, 'una POST fallita e un nuovo tentativo');
        assert.equal(c.destinazioni.length, 2, 'il nuovo tocco apre di nuovo la pagina');
        assert.equal(c.contatore.hidden, true, 'il nuovo tentativo aggiorna il numero');
    });
}

test('riaperta mentre la lettura è in corso, la campanella mostra A già letta: il secondo tocco non apre una seconda pagina', async t => {
    const attesa = rispostaInSospeso();
    const elementi = [ordinaria()];
    const c = centro(t, { elementi, risposte: { [URL_LETTURA]: attesa.risposta } });
    await c.apri();
    clicSulCollegamento(c);
    await attendiGiri();

    // Il server ha già registrato la lettura, ma la risposta alla POST non è ancora arrivata.
    elementi[0].lettaIl = '2026-12-14T17:15:00Z';
    await c.apri();
    const { evento } = clicSulCollegamento(c);
    assert.equal(evento.prevenuto, true, 'il collegamento già letto non parte mentre la sua apertura è in corso');

    attesa.consegna(null);
    await attendiChe(() => c.destinazioni.length === 1, 'pagina aperta');
    await attendiGiri();
    assert.equal(c.destinazioni.length, 1);
    assert.equal(letture(c).length, 1);

    c.finestra.dispatchEvent(new Event('pagehide'));
    const { evento: dopo } = clicSulCollegamento(c);
    assert.equal(dopo.prevenuto, false, 'a lettura conclusa la notifica letta torna un collegamento ordinario');
});

test('A → B → A con due letture in corso: una lettura per notifica, e la fine di A non sblocca B', async t => {
    const attese = { n1: rispostaInSospeso(), n2: rispostaInSospeso() };
    const elementi = [ordinaria(), ordinaria({ id: 'n2', richiestaId: 'r2' })];
    const url = id => `${API_NOTIFICHE}/${id}/lettura`;
    const c = centro(t, { elementi, risposte: { [url('n1')]: attese.n1.risposta, [url('n2')]: attese.n2.risposta } });
    const lettureDi = id => c.chiamate.filter(chiamata => chiamata.url === url(id) && chiamata.metodo === 'POST').length;
    await c.apri();
    for (const id of ['n1', 'n2', 'n1']) {
        clicSulCollegamento(c, {}, id);
        await attendiGiri();
        await c.apri();
    }
    assert.equal(lettureDi('n1'), 1);
    assert.equal(lettureDi('n2'), 1);

    attese.n1.consegna(null);
    await attendiChe(() => c.destinazioni.length === 1, 'pagina di A aperta');
    const { evento } = clicSulCollegamento(c, {}, 'n2');
    assert.equal(evento.prevenuto, true, 'B resta protetta finché la sua lettura non finisce');
    await attendiGiri();
    assert.equal(lettureDi('n2'), 1);

    attese.n2.consegna(Promise.reject(new ErroreHttp(500, null)));
    await attendiChe(() => c.destinazioni.length === 2, 'pagina di B aperta anche dopo l\'errore');
    c.finestra.dispatchEvent(new Event('pagehide'));
    clicSulCollegamento(c, {}, 'n2');
    await attendiChe(() => lettureDi('n2') === 2, 'dopo l\'errore B si può leggere di nuovo');
});

test('con più pagine aperte la rilettura le chiede insieme, al massimo cento notifiche per richiesta', async t => {
    const elementi = Array.from({ length: 130 }, (_, i) => ordinaria({ id: 'n' + (i + 1) }));
    const c = centro(t, { elementi });
    await c.apri();
    for (const { mostrate, attese } of [{ mostrate: 100, attese: ['0/100'] }, { mostrate: 120, attese: ['0/100', '1/100'] }]) {
        while (c.elenco.children.length < mostrate) await c.clic(c.pannello.querySelector('[data-altre-notifiche]'));
        c.chiamate.length = 0;
        await c.centro.rileggiAperto();
        assert.deepEqual(c.chiamate.filter(({ url }) => url.startsWith(`${API_NOTIFICHE}?`))
            .map(({ url }) => new URLSearchParams(url.split('?')[1]))
            .map(parametri => parametri.get('pagina') + '/' + parametri.get('dimensione')), attese);
        assert.equal(c.elenco.children.length, mostrate, 'l’elenco resta quello di prima');
    }
});
