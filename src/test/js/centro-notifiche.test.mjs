import test from 'node:test';
import assert from 'node:assert/strict';
import { setImmediate } from 'node:timers/promises';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    dettaglioNotifica, indirizzoNotifica, indirizzoPagina, motivoErrore, rigaNotifica, testoCampanella, testoVuoto, titoloNotifica
} from '../../main/resources/static/js/centro-notifiche.js';
import { inSerie, mostraContatoreVoce, numeroMostrato, quandoTornaVisibile } from '../../main/resources/static/js/contatori.js';
import { avviaRichiesteNuove, API_RICHIESTE_NUOVE } from '../../main/resources/static/js/richieste-nuove.js';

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

test('ogni notifica apre il contatto, la pratica con il ritorno giusto o la sezione della dashboard', () => {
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
    assert.equal(indirizzoNotifica({ tipo: 'PROMEMORIA_RICEVUTO', comunicazioneId: 'c' }, 'operatore'),
        '/operatore/dashboard#comunicazioni');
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
