/**
 * Azioni della scheda Account del Banco: testi della conservazione e delle conferme, modulo del cambio email con
 * controlli prima dell'invio, conferma esplicita ed esiti del server sul campo o accanto ai pulsanti.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    collegaModificaEmail, confermaCambioEmail, confermaRiattivazione, descriviConservazione
} from '../../main/resources/static/js/azioni-account-banco.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';

const OPT = { id: 'opt-1', nome: 'OPT Alfa', ruolo: 'OPT', stato: 'ATTIVO', email: 'alfa@picus.test' };

test('conservazione: un’OPT entro il periodo ritrova il profilo fino alla data indicata', () => {
    const testo = descriviConservazione({ ruolo: 'OPT', conservatoFino: '2031-12-07T10:00:00Z', profiloConservato: 'true' });
    assert.equal(testo, 'Profilo conservato fino al 7 dicembre 2031: riattivata, l’organizzazione lo ritroverà.');
});

test('conservazione: oltre il periodo l’OPT riparte con il profilo vuoto; per un operatore conta il nuovo accesso', () => {
    assert.match(descriviConservazione({ ruolo: 'OPT', conservatoFino: '2021-03-01T10:00:00Z', profiloConservato: 'false' }),
        /finita il 1 marzo 2021: .*sede, orari, foto e referente vuoti/);
    assert.match(descriviConservazione({ ruolo: 'OPT', profiloConservato: 'false' }), /^La conservazione del profilo è finita: /);
    assert.equal(descriviConservazione({ ruolo: 'OPT' }), 'Riattivata, l’organizzazione ritroverà il suo profilo.');
    assert.equal(descriviConservazione({ ruolo: 'OPERATORE' }), 'L’operatore tornerà a entrare con un nuovo accesso.');
});

test('conferme: riattivazione per ruolo e cambio email diverso per un’OPT attiva o in attesa', () => {
    const riattiva = confermaRiattivazione({ ...OPT, stato: 'REVOCATO', ruolo: 'OPERATORE', nome: 'Mario Bianchi' });
    assert.equal(riattiva.titolo, 'Riattivare l’accesso all’operatore?');
    assert.equal(riattiva.richiesta, 'Mario Bianchi · alfa@picus.test');
    assert.match(riattiva.testo, /sessioni e i link di prima della revoca restano annullati/);
    assert.equal(riattiva.pericolo, undefined);

    const attiva = confermaCambioEmail(OPT, 'nuova@picus.test');
    assert.equal(attiva.richiesta, 'OPT Alfa: da alfa@picus.test a nuova@picus.test');
    assert.match(attiva.testo, /password di sempre/);
    assert.match(confermaCambioEmail({ ...OPT, stato: 'IN_ATTESA_DI_ATTIVAZIONE' }, 'n@picus.test').testo,
        /link di attivazione partirà verso il nuovo indirizzo/);
});

/** Scheda con il pulsante e il modulo come li scrive il server. */
function scheda(t, { conferma = () => true, chiamata, account = OPT } = {}) {
    const radice = new NodoFinto('dialog');
    const apri = new NodoFinto('button');
    apri.setAttribute('data-apri-modifica-email', '');
    const modulo = Object.assign(new NodoFinto('form', { id: 'account-email-modulo' }), { hidden: true });
    const etichetta = new NodoFinto('label', { classe: 'campo' });
    const campo = Object.assign(new NodoFinto('input'), { name: 'email', validity: { typeMismatch: false } });
    etichetta.append(campo);
    const pulsanti = new NodoFinto('div', { classe: 'form-submit' });
    const invio = new NodoFinto('button');
    invio.setAttribute('type', 'submit');
    const annulla = new NodoFinto('button');
    annulla.setAttribute('data-annulla-modifica-email', '');
    pulsanti.append(invio, annulla);
    modulo.append(etichetta, pulsanti);
    modulo.elements = { namedItem: nome => (nome === 'email' ? campo : null) };
    radice.append(apri, modulo);

    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { activeElement: null, createElement: tag => new NodoFinto(tag) }, configurable: true
    });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
    const conferme = [];
    const cambi = [];
    const modifica = collegaModificaEmail(radice, {
        accountAperto: () => account,
        conferma: dati => { conferme.push(dati); return conferma(dati); },
        dopoCambio: (id, esito) => cambi.push([id, esito]),
        chiamata
    });
    const invia = valore => {
        campo.value = valore;
        return modulo.dispatch('submit');
    };
    return { apri, modulo, campo, invio, annulla, pulsanti, conferme, cambi, modifica, invia };
}

const errori = nodo => nodo.querySelectorAll('.picus-errore').map(e => e.textContent);

test('il modulo si apre sotto il pulsante con il focus sul campo e si richiude con Annulla', async t => {
    const s = scheda(t, { chiamata: async () => assert.fail('nessuna richiesta') });

    await s.apri.dispatch('click');
    assert.equal(s.modulo.hidden, false);
    assert.equal(s.apri.getAttribute('aria-expanded'), 'true');
    assert.equal(document.activeElement, s.campo);

    await s.annulla.dispatch('click');
    assert.equal(s.modulo.hidden, true);
    assert.equal(s.apri.getAttribute('aria-expanded'), 'false');
    assert.equal(document.activeElement, s.apri);
});

test('indirizzo vuoto, non valido o uguale all’attuale: errore sul campo, nessuna conferma e nessuna richiesta', async t => {
    const s = scheda(t, { chiamata: async () => assert.fail('nessuna richiesta') });

    await s.invia('  ');
    assert.deepEqual(errori(s.modulo), ['Indica il nuovo indirizzo email']);
    await s.invia(' ALFA@picus.test ');
    assert.deepEqual(errori(s.modulo), ['È già l’indirizzo di accesso di questa organizzazione']);
    s.campo.validity.typeMismatch = true;
    await s.invia('non-valida');
    assert.deepEqual(errori(s.modulo), ['Inserisci un indirizzo email valido']);
    assert.equal(s.conferme.length, 0);
});

test('conferma annullata: nessuna richiesta e modulo ancora aperto', async t => {
    const s = scheda(t, { conferma: () => false, chiamata: async () => assert.fail('nessuna richiesta') });
    await s.apri.dispatch('click');

    await s.invia('nuova@picus.test');

    assert.equal(s.conferme[0].richiesta, 'OPT Alfa: da alfa@picus.test a nuova@picus.test');
    assert.equal(s.modulo.hidden, false);
});

test('cambio riuscito: una sola PUT, modulo chiuso e l’elenco riceve l’esito del server', async t => {
    const chiamate = [];
    const esito = { accountId: 'opt-1', email: 'nuova@picus.test', stato: 'ATTIVO', messaggio: 'Email di accesso aggiornata.' };
    const s = scheda(t, { chiamata: async (url, opzioni) => { chiamate.push([url, opzioni]); return esito; } });
    await s.apri.dispatch('click');

    await s.invia(' nuova@picus.test ');

    assert.deepEqual(chiamate, [['/api/opt/opt-1/email', { method: 'PUT', body: { email: 'nuova@picus.test' } }]]);
    assert.equal(s.modulo.hidden, true);
    assert.deepEqual(s.cambi, [['opt-1', esito]]);
    assert.equal(document.activeElement, s.apri);
    assert.equal(s.invio.disabled, false);
});

test('indirizzo già usato: il messaggio del server va sul campo e il modulo resta aperto', async t => {
    const messaggio = 'Questo indirizzo appartiene a un account revocato: si può riutilizzare solo riattivando la stessa utenza';
    const s = scheda(t, { chiamata: async () => { throw new ErroreHttp(409, { messaggio, campi: { email: messaggio } }); } });
    await s.apri.dispatch('click');

    await s.invia('revocato@picus.test');

    assert.deepEqual(errori(s.modulo), [messaggio]);
    assert.equal(s.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(s.modulo.hidden, false);
    assert.equal(s.cambi.length, 0);
});

test('permesso negato o account cambiato: l’errore generale compare accanto ai pulsanti', async t => {
    const s = scheda(t, { chiamata: async () => { throw new ErroreHttp(409, { messaggio: 'L’account è revocato: riattivalo prima di cambiare l’email di accesso.' }); } });
    await s.invia('nuova@picus.test');
    assert.deepEqual(errori(s.pulsanti), ['L’account è revocato: riattivalo prima di cambiare l’email di accesso.']);

    const negato = scheda(t, { chiamata: async () => { throw new ErroreHttp(403, null); } });
    await negato.invia('nuova@picus.test');
    assert.match(errori(negato.pulsanti)[0], /Non hai il permesso/);
});

test('senza modulo nella scheda il collegamento non fa nulla', () => {
    assert.doesNotThrow(() => collegaModificaEmail(null, { accountAperto: () => null, conferma: () => true, dopoCambio() {} }).chiudi());
});
