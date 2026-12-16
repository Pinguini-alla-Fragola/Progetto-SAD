/**
 * Scheda «Assistenti AI» dell'account (profilo di OPT e operatori, «Il tuo assistente» del Banco): tre passi senza
 * assistenti o l'elenco dei collegati, le azioni da confermare in cima con «Conferma» e «Annulla» diretti, lo
 * scollegamento con la conferma nella riga e la lettura solo quando la scheda si vede.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { EVENTI, EVENTO_AZIONI_ASSISTENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import {
    API_ACCOUNT_ASSISTENTI, avviaAssistentiAccount, azioneInAttesa, descriviAzione, descriviPermessi, descriviUso,
    indirizzoCollegamento, indirizzoDecisione
} from '../../main/resources/static/js/assistenti-account.js';

/** 14 dicembre 2026, 18:20 a Roma. */
const ADESSO = Date.parse('2026-12-14T17:20:00Z');
const INDIRIZZO = 'https://picus.example/mcp';

/** Nodo che risale ai genitori con closest, come nel browser. */
class Nodo extends NodoFinto {
    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }
}

function nodo(tag, attributi = {}, ...figli) {
    const creato = new Nodo(tag);
    for (const [nome, valore] of Object.entries(attributi)) {
        if (nome === 'hidden') creato.hidden = valore;
        else creato.setAttribute(nome, valore);
        if (nome.startsWith('data-')) creato.dataset[nome.slice(5).replace(/-([a-z])/g, (_, c) => c.toUpperCase())] = valore;
    }
    creato.append(...figli);
    return creato;
}

const azione = (campi = {}) => ({
    id: 'a1', tipo: 'rispondi_disponibilita', etichetta: 'Rispondere «Disponibile» alla richiesta R-0001',
    riepilogo: 'Misura di prova · Comune di Prova', assistente: 'Assistente Esempio',
    preparataIl: '2026-12-14T17:14:00Z', scadeIl: '2026-12-14T17:24:00Z', completa: false,
    pagina: '/assistenti/azioni/a1', ...campi
});

const collegato = (campi = {}) => ({
    id: 'c1', nome: 'Assistente Esempio', dominio: 'assistente.example',
    permessi: ['Leggere il tuo lavoro', 'Preparare azioni da confermare'], azioni: true,
    collegatoIl: '2026-12-02T09:00:00Z', ultimoUsoIl: '2026-12-14T17:14:00Z', scadeIl: '2027-03-14T17:14:00Z', ...campi
});

/** La scheda come la scrive il frammento assistenti-account, con il server simulato. */
function pagina(t, { dati = {}, risposte = {}, visibile = true, modo = 'completo', appunti = null } = {}) {
    const area = nodo('section', { class: 'area-panel' });
    const pannello = nodo('section', { role: 'tabpanel', hidden: !visibile });
    const radice = nodo('div', { 'data-assistenti-account': '', 'data-modo': modo },
        nodo('p', { 'data-assistenti-spento': '', hidden: true }),
        nodo('p', { 'data-assistenti-stato': '' }),
        nodo('button', { 'data-assistenti-riprova': '', hidden: true }),
        nodo('section', { 'data-assistenti-attesa': '', hidden: true },
            nodo('ul', { 'data-azioni-elenco': '' }), nodo('p', { 'data-azioni-esito': '' })),
        nodo('section', { 'data-assistenti-passi': '', hidden: true },
            nodo('li', { 'data-copia-area': '' }, nodo('code', { 'data-indirizzo': '' }), nodo('button', { 'data-copia': '' }),
                nodo('p', { 'data-copia-esito': '' }))),
        nodo('section', { 'data-assistenti-collegati': '', hidden: true },
            nodo('ul', { 'data-collegati-elenco': '' }), nodo('p', { 'data-collegati-esito': '' }),
            nodo('div', { 'data-copia-area': '' }, nodo('code', { 'data-indirizzo': '' }), nodo('button', { 'data-copia': '' }),
                nodo('p', { 'data-copia-esito': '' }))));
    area.append(pannello);
    pannello.append(radice);
    const inviati = [];
    const documento = conEventi({
        querySelectorAll: selettore => (selettore === '[data-assistenti-account]' ? [radice] : []),
        createElement: tag => new Nodo(tag),
        createElementNS: (_, tag) => new Nodo(tag),
        createTextNode: testo => String(testo),
        body: new Nodo('body'),
        activeElement: null
    });
    const invia = documento.dispatchEvent;
    documento.dispatchEvent = evento => {
        inviati.push(evento.type);
        return invia(evento);
    };
    sostituisciGlobali(t, { document: documento });
    const chiamate = [];
    const server = { attivi: true, indirizzo: INDIRIZZO, collegati: [], daConfermare: [], ...dati };
    const copiati = [];
    const avvio = avviaAssistentiAccount({
        documento,
        segui: () => () => {},
        adesso: () => ADESSO,
        appunti: appunti ?? { writeText: async testo => { copiati.push(testo); } },
        chiama: async (url, opzioni = {}) => {
            chiamate.push({ url, metodo: opzioni.method ?? 'GET' });
            const risposta = risposte[url];
            if (risposta instanceof Error) throw risposta;
            if (typeof risposta === 'function') return risposta();
            if (risposta !== undefined) return risposta;
            return url === API_ACCOUNT_ASSISTENTI ? structuredClone(server) : null;
        }
    });
    const parte = selettore => radice.querySelector(selettore);
    return {
        radice, pannello, documento, chiamate, server, inviati, copiati, avvio, parte,
        righeAzioni: () => parte('[data-azioni-elenco]').children,
        righeCollegati: () => parte('[data-collegati-elenco]').children,
        pulsante: (riga, testo) => riga.querySelectorAll('button').find(b => b.textContent === testo),
        clic: async pulsante => {
            await pulsante.dispatch('click', { target: pulsante });
            await attendiGiri(3);
        },
        mostra: async () => {
            pannello.hidden = false;
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello }, documento);
            await attendiGiri(3);
        },
        nascondi: () => {
            pannello.hidden = true;
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: null }, documento);
        }
    };
}

test('indirizzi delle API e testi delle righe', () => {
    assert.equal(indirizzoDecisione('a/1', 'conferma'), '/api/assistenti/azioni/a%2F1/conferma');
    assert.equal(indirizzoCollegamento('c 1'), '/api/assistenti/collegamenti/c%201');
    assert.equal(descriviAzione(azione()),
        'Misura di prova · Comune di Prova · preparata da Assistente Esempio alle 18:14');
    assert.equal(descriviUso(collegato(), ADESSO), 'Usato oggi alle 18:14');
    assert.equal(descriviUso(collegato({ ultimoUsoIl: null }), ADESSO), 'Collegato il 2 dicembre, non ancora usato');
    assert.equal(descriviPermessi(collegato()), 'Legge i dati del tuo ruolo e prepara azioni che confermi tu.');
    assert.equal(descriviPermessi(collegato({ azioni: false })), 'Legge i dati del tuo ruolo.');
    assert.equal(azioneInAttesa(azione(), ADESSO), true);
    assert.equal(azioneInAttesa(azione({ scadeIl: '2026-12-14T17:19:00Z' }), ADESSO), false);
    assert.equal(azioneInAttesa(azione({ esito: 'ESEGUITA' }), ADESSO), false);
});

test('la scheda legge solo quando si vede e rilegge a ogni nuova apertura', async t => {
    const p = pagina(t, { visibile: false });
    await p.avvio;
    assert.deepEqual(p.chiamate, []);

    await p.mostra();
    assert.deepEqual(p.chiamate.map(({ url }) => url), [API_ACCOUNT_ASSISTENTI]);
    pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: p.pannello }, p.documento);
    await attendiGiri(3);
    assert.equal(p.chiamate.length, 1, 'già in vista: nessuna nuova lettura');

    p.nascondi();
    await p.mostra();
    assert.equal(p.chiamate.length, 2);
});

test('senza assistenti: i tre passi con l’indirizzo, senza «Da confermare» né elenco', async t => {
    const p = pagina(t);
    await p.avvio;
    await attendiGiri(3);

    assert.equal(p.parte('[data-assistenti-passi]').hidden, false);
    assert.equal(p.parte('[data-assistenti-collegati]').hidden, true);
    assert.equal(p.parte('[data-assistenti-attesa]').hidden, true);
    assert.equal(p.parte('[data-assistenti-spento]').hidden, true);
    for (const codice of p.radice.querySelectorAll('[data-indirizzo]')) assert.equal(codice.textContent, INDIRIZZO);

    const copia = p.parte('[data-assistenti-passi] [data-copia]');
    await p.radice.dispatch('click', { target: copia });
    await attendiGiri(2);
    assert.deepEqual(p.copiati, [INDIRIZZO]);
    assert.equal(copia.textContent, 'Copiato', 'la conferma è sul pulsante');
    assert.equal(copia.classList.contains('fatto'), true);
    assert.equal(p.parte('[data-assistenti-passi] [data-copia-esito]').textContent, '', 'nessun testo sotto l’indirizzo');
});

test('due tocchi ravvicinati su «Copia» scrivono negli appunti una volta sola', async t => {
    let fine;
    let scritture = 0;
    const appunti = { writeText: () => { scritture += 1; return new Promise(risolvi => { fine = risolvi; }); } };
    const p = pagina(t, { appunti });
    await p.avvio;
    await attendiGiri(3);
    const copia = p.parte('[data-assistenti-passi] [data-copia]');

    await p.radice.dispatch('click', { target: copia });
    await p.radice.dispatch('click', { target: copia });
    assert.equal(scritture, 1);
    fine();
    await attendiGiri(2);
    assert.equal(copia.textContent, 'Copiato');
});

test('una copia non riuscita dopo una riuscita non lascia la conferma accanto all’errore', async t => {
    let riesce = true;
    const appunti = { writeText: async () => { if (!riesce) throw new Error('negato'); } };
    const p = pagina(t, { appunti });
    await p.avvio;
    await attendiGiri(3);
    const copia = p.parte('[data-assistenti-passi] [data-copia]');

    await p.radice.dispatch('click', { target: copia });
    await attendiGiri(2);
    assert.equal(copia.textContent, 'Copiato');
    riesce = false;
    await p.radice.dispatch('click', { target: copia });
    await attendiGiri(2);

    assert.equal(copia.classList.contains('fatto'), false);
    assert.notEqual(copia.textContent, 'Copiato');
    assert.match(p.parte('[data-assistenti-passi] [data-copia-esito]').textContent, /Copia non riuscita/);
});

test('con assistenti: «I tuoi assistenti» con cosa può fare e ultimo uso, al posto dei tre passi', async t => {
    const p = pagina(t, { dati: { collegati: [collegato()] } });
    await p.avvio;
    await attendiGiri(3);

    assert.equal(p.parte('[data-assistenti-passi]').hidden, true);
    assert.equal(p.parte('[data-assistenti-collegati]').hidden, false);
    const [riga] = p.righeCollegati();
    assert.equal(riga.dataset.collegamento, 'c1');
    assert.match(riga.textContent, /Assistente Esempio/);
    assert.equal(riga.querySelector('.assistenti-fa').textContent,
        'Legge i dati del tuo ruolo e prepara azioni che confermi tu.');
    assert.equal(riga.querySelector('.picus-meta').textContent, 'Usato oggi alle 18:14');
    assert.equal(p.pulsante(riga, 'Scollega').getAttribute('aria-label'), 'Scollega Assistente Esempio');
});

test('il Banco ha spento gli assistenti del ruolo: compare l’avviso', async t => {
    const p = pagina(t, { dati: { attivi: false, collegati: [collegato()] } });
    await p.avvio;
    await attendiGiri(3);
    assert.equal(p.parte('[data-assistenti-spento]').hidden, false);
});

test('«Da confermare» in cima: scadenza, «Conferma» e «Annulla»; «Completa e conferma» porta alla pagina', async t => {
    const p = pagina(t, { dati: { daConfermare: [azione(),
        azione({ id: 'a2', tipo: 'proponi_appuntamento', etichetta: 'Proporre un appuntamento per la richiesta R-0002',
            completa: true, pagina: '/assistenti/azioni/a2' })] } });
    await p.avvio;
    await attendiGiri(3);

    assert.equal(p.parte('[data-assistenti-attesa]').hidden, false);
    const [semplice, completa] = p.righeAzioni();
    assert.match(semplice.textContent, /Rispondere «Disponibile» alla richiesta R-0001/);
    assert.match(semplice.textContent, /preparata da Assistente Esempio alle 18:14 · scade alle 18:24/);
    assert.ok(p.pulsante(semplice, 'Conferma'));
    assert.ok(p.pulsante(semplice, 'Annulla'));
    const link = completa.querySelector('a');
    assert.equal(link.textContent, 'Completa e conferma');
    assert.equal(link.href, '/assistenti/azioni/a2');
    assert.equal(p.pulsante(completa, 'Conferma'), undefined);
    assert.ok(p.pulsante(completa, 'Annulla'));
});

test('un’azione già scaduta si mostra senza pulsanti', async t => {
    const p = pagina(t, { dati: { daConfermare: [azione({ scadeIl: '2026-12-14T17:19:00Z' })] } });
    await p.avvio;
    await attendiGiri(3);
    const [riga] = p.righeAzioni();
    assert.match(riga.textContent, /Scaduta: non è partita\./);
    assert.equal(riga.querySelectorAll('button').length, 0);
    assert.equal(riga.hasAttribute('data-annullata'), true);
});

test('«Conferma» chiama il server e la riga dice com’è andata; la campanella rilegge il contatore', async t => {
    const p = pagina(t, {
        dati: { daConfermare: [azione()] },
        risposte: { [indirizzoDecisione('a1', 'conferma')]: { esito: 'ESEGUITA', messaggio: 'Risposta inviata al Banco.' } }
    });
    await p.avvio;
    await attendiGiri(3);

    await p.clic(p.pulsante(p.righeAzioni()[0], 'Conferma'));
    assert.deepEqual(p.chiamate.at(-1), { url: '/api/assistenti/azioni/a1/conferma', metodo: 'POST' });
    const [riga] = p.righeAzioni();
    assert.equal(riga.hasAttribute('data-fatta'), true);
    assert.equal(riga.querySelector('.picus-meta').textContent,
        'Risposta inviata al Banco. L’assistente lo saprà alla prossima domanda.');
    assert.equal(riga.querySelectorAll('button').length, 0);
    assert.equal(globalThis.document.activeElement, riga);
    assert.equal(p.parte('[data-azioni-esito]').textContent, '', 'l’esito sta nella riga, non si ripete sotto');
    assert.ok(p.inviati.includes('notifiche:lette'));

    // La rilettura dopo la scelta non elenca più l'azione: la riga conclusa resta con il suo esito.
    p.server.daConfermare = [];
    p.documento.dispatchEvent(new CustomEvent(EVENTO_AZIONI_ASSISTENTI));
    await attendiGiri(3);
    assert.equal(p.righeAzioni().length, 1);
    assert.equal(p.righeAzioni()[0].hasAttribute('data-fatta'), true);
});

test('«Annulla» chiude l’azione senza cambiare nulla', async t => {
    const p = pagina(t, {
        dati: { daConfermare: [azione()] },
        risposte: { [indirizzoDecisione('a1', 'annullamento')]: { esito: 'ANNULLATA', messaggio: 'Annullata.' } }
    });
    await p.avvio;
    await attendiGiri(3);

    await p.clic(p.pulsante(p.righeAzioni()[0], 'Annulla'));
    assert.deepEqual(p.chiamate.at(-1), { url: '/api/assistenti/azioni/a1/annullamento', metodo: 'POST' });
    const [riga] = p.righeAzioni();
    assert.equal(riga.hasAttribute('data-annullata'), true);
    assert.equal(riga.querySelector('.picus-meta').textContent, 'Annullata: non è cambiato nulla.');
});

test('un’azione che non si può più confermare si chiude con il motivo del server', async t => {
    const p = pagina(t, {
        dati: { daConfermare: [azione()] },
        risposte: { [indirizzoDecisione('a1', 'conferma')]:
            new ErroreHttp(409, { esito: 'NON_CONFERMABILE', messaggio: 'L’azione è scaduta: non è partita.' }) }
    });
    await p.avvio;
    await attendiGiri(3);

    await p.clic(p.pulsante(p.righeAzioni()[0], 'Conferma'));
    const [riga] = p.righeAzioni();
    assert.equal(riga.querySelector('.picus-meta').textContent, 'L’azione è scaduta: non è partita.');
    assert.equal(riga.querySelectorAll('button').length, 0);
});

test('senza rete i pulsanti restano per riprovare e l’errore si vede', async t => {
    const p = pagina(t, {
        dati: { daConfermare: [azione()] },
        risposte: { [indirizzoDecisione('a1', 'conferma')]: new TypeError('Failed to fetch') }
    });
    await p.avvio;
    await attendiGiri(3);

    const conferma = p.pulsante(p.righeAzioni()[0], 'Conferma');
    await p.clic(conferma);
    assert.equal(conferma.hasAttribute('aria-disabled'), false);
    assert.equal(p.pulsante(p.righeAzioni()[0], 'Annulla').hasAttribute('aria-disabled'), false);
    const esito = p.parte('[data-azioni-esito]');
    assert.match(esito.textContent, /Connessione interrotta/);
    assert.equal(esito.classList.contains('picus-errore'), true);
    assert.equal(p.inviati.includes('notifiche:lette'), false);
});

test('«Scollega» chiede conferma nella riga; «Annulla» rimette il pulsante senza chiamare il server', async t => {
    const p = pagina(t, { dati: { collegati: [collegato()] } });
    await p.avvio;
    await attendiGiri(3);
    const [riga] = p.righeCollegati();

    await p.clic(p.pulsante(riga, 'Scollega'));
    const posto = riga.querySelector('.assistenti-azioni');
    assert.equal(posto.classList.contains('scollega-conferma'), true);
    assert.match(posto.textContent, /Scollegare Assistente Esempio\?/);
    const si = posto.querySelector('.btn-danger');
    assert.equal(globalThis.document.activeElement, si);

    await p.clic(p.pulsante(riga, 'Annulla'));
    assert.equal(posto.classList.contains('scollega-conferma'), false);
    assert.equal(posto.children.length, 1);
    assert.equal(globalThis.document.activeElement, posto.children[0]);
    assert.equal(p.chiamate.filter(({ metodo }) => metodo === 'DELETE').length, 0);
});

test('confermato «Scollega», il server riceve il collegamento e la riga dice «Scollegato adesso.»', async t => {
    const p = pagina(t, { dati: { collegati: [collegato()] } });
    await p.avvio;
    await attendiGiri(3);
    const [riga] = p.righeCollegati();

    await p.clic(p.pulsante(riga, 'Scollega'));
    await p.clic(riga.querySelector('.btn-danger'));
    assert.deepEqual(p.chiamate.at(-1), { url: '/api/assistenti/collegamenti/c1', metodo: 'DELETE' });
    assert.equal(riga.querySelector('.picus-meta').textContent, 'Scollegato adesso.');
    assert.equal(riga.querySelector('.assistenti-fa'), null);
    assert.equal(riga.querySelectorAll('button').length, 0);
    assert.equal(p.parte('[data-collegati-esito]').textContent, '', 'la riga dice già «Scollegato adesso.»');
});

test('se lo scollegamento non riesce, torna il pulsante e si vede l’errore', async t => {
    const p = pagina(t, {
        dati: { collegati: [collegato()] },
        risposte: { [indirizzoCollegamento('c1')]: new ErroreHttp(500, { messaggio: 'Errore del server.' }) }
    });
    await p.avvio;
    await attendiGiri(3);
    const [riga] = p.righeCollegati();

    await p.clic(p.pulsante(riga, 'Scollega'));
    await p.clic(riga.querySelector('.btn-danger'));
    assert.equal(riga.querySelector('.assistenti-azioni').children.length, 1);
    assert.equal(p.parte('[data-collegati-esito]').classList.contains('picus-errore'), true);
});

test('nel blocco compatto del Banco ci sono solo le azioni e l’indirizzo', async t => {
    const p = pagina(t, { modo: 'compatto', dati: { collegati: [collegato()], daConfermare: [azione()] } });
    await p.avvio;
    await attendiGiri(3);
    assert.equal(p.parte('[data-assistenti-attesa]').hidden, false);
    assert.equal(p.parte('[data-assistenti-passi]').hidden, true);
    assert.equal(p.parte('[data-assistenti-collegati]').hidden, true);
});
