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
function centro(t, { elementi, risposte = {}, area = 'opt' }) {
    const documento = documentoFinto(t);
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
        segui: () => () => {},
        adesso: () => adesso,
        leggi: async (url, opzioni = {}) => {
            chiamate.push({ url, metodo: opzioni.method ?? 'GET' });
            if (url === `${API_NOTIFICHE}/non-lette`) return { nonLette };
            if (url.startsWith(`${API_NOTIFICHE}?`)) return { elementi: structuredClone(elementi), totale: elementi.length };
            const risposta = risposte[url];
            if (risposta instanceof Error) throw risposta;
            return risposta ?? null;
        }
    });
    const elenco = pannello.querySelector('[data-elenco-notifiche]');
    return {
        centro: centroCollegato, elenco, annuncio, chiamate, destinazioni, eventi, finestra, pannello,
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
    const c = centro(t, { elementi: [notifica({ scadeIl: new Date(ADESSO + 20).toISOString() })] });
    await c.apri();
    const [voce] = c.elenco.children;
    assert.ok(pulsanteDi(voce, 'Conferma'));
    const contatori = c.chiamate.filter(({ url }) => url === `${API_NOTIFICHE}/non-lette`).length;

    c.imposta({ ora: ADESSO + 60_000 });
    await new Promise(risolvi => setTimeout(risolvi, 350));
    await attendiGiri(3);
    assert.equal(voce.querySelector('.notifica-titolo').textContent, 'Scaduta: non è partita');
    assert.equal(voce.querySelectorAll('button').length, 0);
    assert.equal(c.chiamate.filter(({ url }) => url === `${API_NOTIFICHE}/non-lette`).length, contatori + 1);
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

test('lettura non riuscita: la pagina si apre comunque e la notifica resta da leggere, anche al tocco seguente', async t => {
    for (const [nome, errore, letta] of [['404', new ErroreHttp(404, null), true],
        ['500', new ErroreHttp(500, null), false], ['rete', new TypeError('Failed to fetch'), false]]) {
        await t.test(nome, async st => {
            const c = centro(st, { elementi: [ordinaria()], risposte: { [URL_LETTURA]: errore } });
            await c.apri();
            clicSulCollegamento(c);
            await attendiChe(() => c.destinazioni.length === 1, 'pagina aperta');
            assert.equal(Boolean(c.centro.mostrate[0].lettaIl), letta);
            if (letta) return;
            c.finestra.dispatchEvent(new Event('pagehide'));
            clicSulCollegamento(c);
            await attendiChe(() => c.destinazioni.length === 2, 'seconda apertura');
            assert.equal(letture(c).length, 2, 'dopo un errore il tocco seguente riprova la lettura');
        });
    }
});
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
