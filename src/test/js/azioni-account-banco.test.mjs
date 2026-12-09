/**
 * Azioni del dettaglio di un account del Banco: testi della conservazione e delle conferme, modulo del cambio email
 * con controlli prima dell'invio, conferma esplicita ed esiti del server sul campo o accanto ai pulsanti.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    collegaModificaEmail, confermaCambioEmail, confermaRiattivazione, descriviConservazione, sezioneModificaEmail
} from '../../main/resources/static/js/azioni-account-banco.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';

const OPT = { id: 'opt-1', nome: 'OPT Alfa', ruolo: 'OPT', stato: 'ATTIVO', email: 'alfa@picus.test' };

test('conservazione: un’OPT entro il periodo ritrova il profilo fino alla data indicata', () => {
    const testo = descriviConservazione({ ruolo: 'OPT', conservatoFino: '2031-12-07T10:00:00Z', profiloConservato: 'true' });
    assert.equal(testo, 'Profilo conservato fino al 7 dicembre 2031: riattivata, l’organizzazione lo ritroverà.');
});

test('conservazione: oltre il periodo l’OPT riparte con il profilo vuoto; per un operatore conta il nuovo accesso', () => {
    assert.match(descriviConservazione({ ruolo: 'OPT', conservatoFino: '2021-03-01T10:00:00Z', profiloConservato: 'false' }),
        /finita il 1 marzo 2021: .*sede, foto e referente vuoti/);
    assert.match(descriviConservazione({ ruolo: 'OPT', profiloConservato: 'false' }), /^La conservazione del profilo è finita: /);
    assert.equal(descriviConservazione({ ruolo: 'OPT' }), 'Riattivata, l’organizzazione ritroverà il suo profilo.');
    assert.equal(descriviConservazione({ ruolo: 'OPERATORE' }), 'L’operatore tornerà a entrare con un nuovo accesso.');
});

test('conservazione: oltre il periodo l’operatore riparte dal solo comune scelto dal Banco', () => {
    assert.equal(descriviConservazione({ ruolo: 'OPERATORE', conservatoFino: '2021-03-01T10:00:00Z', profiloConservato: 'false' }),
        'La conservazione dei dati è finita il 1 marzo 2021: riattivato, l’operatore tornerà a entrare con un nuovo '
        + 'accesso e ripartirà dal solo comune scelto dal Banco.');
    assert.match(descriviConservazione({ ruolo: 'OPERATORE', profiloConservato: 'false' }),
        /^La conservazione dei dati è finita: riattivato, /);
    assert.equal(descriviConservazione({ ruolo: 'OPERATORE', conservatoFino: '2031-12-07T10:00:00Z', profiloConservato: 'true' }),
        'L’operatore tornerà a entrare con un nuovo accesso.');
});

test('conferme: la domanda ha il nome dell’account e il testo dice cosa succede; «Indietro» è quello predefinito', () => {
    assert.deepEqual(confermaRiattivazione({ ...OPT, stato: 'REVOCATO', ruolo: 'OPERATORE', nome: 'Mario Bianchi' }), {
        titolo: 'Riattivare l’accesso di Mario Bianchi?', testo: 'L’operatore tornerà a entrare con un nuovo accesso.',
        azione: 'Riattiva'
    });
    assert.deepEqual(confermaCambioEmail(OPT, 'nuova@picus.test'), {
        titolo: 'Cambiare l’email di accesso di OPT Alfa?',
        testo: 'Da ora entrerà con nuova@picus.test e la password di sempre. I link inviati al vecchio indirizzo smettono di valere.',
        azione: 'Cambia'
    });
    assert.equal(confermaCambioEmail({ ...OPT, stato: 'IN_ATTESA_DI_ATTIVAZIONE' }, 'n@picus.test').testo,
        'Il link di attivazione partirà verso n@picus.test; quello inviato al vecchio indirizzo smette di valere.');
});

/** Sezione dell'email di accesso costruita come nel dettaglio dell'account. */
function scheda(t, { conferma = () => true, chiamata, account = OPT } = {}) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        value: { activeElement: null, createElement: tag => new NodoFinto(tag) }, configurable: true
    });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'document', precedente);
        else delete globalThis.document;
    });
    const radice = sezioneModificaEmail();
    const apri = radice.querySelector('button[data-apri-modifica-email]');
    const modulo = radice.querySelector('#account-email-modulo');
    const campo = Object.assign(modulo.querySelector('input'), { validity: { typeMismatch: false } });
    modulo.elements = { namedItem: nome => (nome === 'email' ? campo : null) };
    const pulsanti = modulo.querySelector('.form-submit');
    const invio = modulo.querySelector('button[type="submit"]');
    const annulla = modulo.querySelector('button[data-annulla-modifica-email]');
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

test('la sezione dice a cosa serve l’email di accesso e tiene il modulo chiuso finché non si sceglie «Modifica»', t => {
    const s = scheda(t, { chiamata: async () => assert.fail('nessuna richiesta') });

    assert.equal(s.apri.textContent, 'Modifica');
    assert.equal(s.apri.getAttribute('aria-controls'), 'account-email-modulo');
    assert.equal(s.modulo.hidden, true);
    assert.equal(s.campo.name, 'email');
    assert.equal(s.campo.type, 'email');
    assert.equal(s.invio.textContent, 'Cambia email');
});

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
    assert.deepEqual(errori(s.modulo), ['È già l’indirizzo di accesso di questo account']);
    s.campo.validity.typeMismatch = true;
    await s.invia('non-valida');
    assert.deepEqual(errori(s.modulo), ['Inserisci un indirizzo email valido']);
    assert.equal(s.conferme.length, 0);
});

test('conferma annullata: nessuna richiesta e modulo ancora aperto', async t => {
    const s = scheda(t, { conferma: () => false, chiamata: async () => assert.fail('nessuna richiesta') });
    await s.apri.dispatch('click');

    await s.invia('nuova@picus.test');

    assert.equal(s.conferme[0].titolo, 'Cambiare l’email di accesso di OPT Alfa?');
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

test('per un operatore il cambio va all’API degli operatori', async t => {
    const chiamate = [];
    const s = scheda(t, {
        account: { id: 'op-1', nome: 'Mario Rossi', ruolo: 'OPERATORE', stato: 'IN_ATTESA_DI_ATTIVAZIONE', email: 'mario@picus.test' },
        chiamata: async url => { chiamate.push(url); return { email: 'm.rossi@picus.test' }; }
    });

    await s.invia('m.rossi@picus.test');

    assert.deepEqual(chiamate, ['/api/operatori/op-1/email']);
    assert.match(s.conferme[0].testo, /^Il link di attivazione partirà verso m\.rossi@picus\.test;/);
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
