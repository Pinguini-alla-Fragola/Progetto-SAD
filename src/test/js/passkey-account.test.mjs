/**
 * Passkey dell'account, la stessa sezione per OPT, operatore e Banco: descrizione delle righe, nome obbligatorio
 * all'aggiunta (nel modulo del Banco o nella finestra dei profili), nuovo nome senza password e finestre con lo schema
 * dei dialoghi di conferma, con browser e server simulati.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, prossimoGiro, rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';
import {
    NOME_MANCANTE, collegaPasskeyAccount, collegaPasskeyDellaPagina, descriviPasskey
} from '../../main/resources/static/js/passkey-account.js';

const ELENCO = '/api/utenze/passkey';

test('righe: data di aggiunta e ultimo uso nel calendario di Roma', () => {
    const ora = new Date('2026-12-07T23:30:00Z'); // 8 dicembre, 0:30 a Roma
    const creataIl = '2026-12-02T09:00:00Z';

    assert.equal(descriviPasskey({ creataIl, ultimoUsoIl: '2026-12-07T23:10:00Z' }, ora),
        'Aggiunta il 2 dic 2026 · usata oggi');
    assert.equal(descriviPasskey({ creataIl, ultimoUsoIl: '2026-12-07T22:00:00Z' }, ora),
        'Aggiunta il 2 dic 2026 · usata ieri', 'le 23 del 7 a Roma sono ieri, anche se in UTC è lo stesso giorno');
    assert.equal(descriviPasskey({ creataIl, ultimoUsoIl: '2026-11-28T10:00:00Z' }, ora),
        'Aggiunta il 2 dic 2026 · usata il 28 nov 2026');
    assert.equal(descriviPasskey({ creataIl, ultimoUsoIl: null }, ora), 'Aggiunta il 2 dic 2026 · mai usata');
});

/** Campo dentro la sua etichetta, come nel frammento: closest('label') trova l'etichetta. */
function campo(nome, { tipo = 'text' } = {}) {
    const etichetta = new NodoFinto('label', { classe: 'campo' });
    const input = Object.assign(new NodoFinto('input'), { name: nome, type: tipo });
    input.closest = selettore => (selettore === 'label' ? etichetta : null);
    etichetta.append(input);
    return { etichetta, input };
}

function modulo(campi, ...altri) {
    const form = new NodoFinto('form');
    for (const { etichetta } of Object.values(campi)) form.append(etichetta);
    form.append(...altri);
    form.elements = { namedItem: nome => campi[nome]?.input ?? null };
    form.reset = () => { for (const { input } of Object.values(campi)) input.value = ''; };
    return form;
}

function pulsanteInvio(testo) {
    const pulsante = new NodoFinto('button');
    pulsante.setAttribute('type', 'submit');
    pulsante.textContent = testo;
    return pulsante;
}

/** Sezione come la scrive il frammento passkeyAccount(inLinea), con browser e server simulati. */
function pagina(t, { inLinea = false, passkey = [] } = {}) {
    const chiamate = [];
    let elenco = passkey;
    const definisci = (nome, valore) => sostituisciGlobale(t, nome, valore);
    definisci('document', { activeElement: null, createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag), createTextNode: testo => String(testo) });
    definisci('navigator', { credentials: { create: async () => { throw new Error('non previsto'); } } });
    definisci('PublicKeyCredential', class {});
    definisci('fetch', async (url, opzioni = {}) => {
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        const metodo = opzioni.method ?? 'GET';
        const corpo = opzioni.body && JSON.parse(opzioni.body);
        chiamate.push({ metodo, url, corpo });
        if (metodo === 'GET' && url === ELENCO) return Response.json(elenco);
        if (metodo === 'POST' && url === `${ELENCO}/registrazione/opzioni`) {
            return Response.json({ publicKey: { challenge: 'AQ', user: { id: 'Bw', name: 'a', displayName: 'A' }, rp: { name: 'PICUS' } } });
        }
        const rinomina = url.match(/^\/api\/utenze\/passkey\/([^/]+)\/etichetta$/);
        if (metodo === 'PUT' && rinomina) {
            elenco = elenco.map(p => (p.id === rinomina[1] ? { ...p, etichetta: corpo.etichetta } : p));
            return Response.json(elenco.find(p => p.id === rinomina[1]));
        }
        const rimozione = url.match(/^\/api\/utenze\/passkey\/([^/]+)\/rimozione$/);
        if (metodo === 'POST' && rimozione) {
            elenco = elenco.filter(p => p.id !== rimozione[1]);
            return new Response(null, { status: 204 });
        }
        return Response.json({ messaggio: 'Non previsto' }, { status: 500 });
    });

    const sezione = new NodoFinto('section');
    const parte = (tag, nome) => {
        const nodo = new NodoFinto(tag);
        nodo.setAttribute(`data-passkey-${nome}`, '');
        return nodo;
    };
    const nomeInLinea = inLinea ? campo('etichetta') : null;
    const form = modulo(inLinea ? { etichetta: nomeInLinea } : {}, pulsanteInvio('Aggiungi passkey'));
    form.setAttribute('data-passkey-form', '');
    const lista = parte('ul', 'elenco');
    const vuoto = parte('p', 'vuoto');
    const esito = parte('p', 'esito');

    const dialogo = parte('dialog', 'conferma');
    const titolo = new NodoFinto('h2');
    const testo = parte('p', 'testo');
    const annulla = new NodoFinto('button');
    annulla.setAttribute('data-annulla', '');
    const conferma = pulsanteInvio('Conferma');
    const campiDialogo = { etichetta: campo('etichetta'), password: campo('password', { tipo: 'password' }) };
    const formDialogo = modulo(campiDialogo, annulla, conferma);
    dialogo.append(titolo, testo, formDialogo);
    // Come nel browser: alla chiusura la finestra non è più aperta quando arriva l'evento close.
    dialogo.close = () => { dialogo.open = false; return dialogo.dispatch('close'); };
    sezione.append(form, lista, vuoto, esito, dialogo);

    /** Invia la finestra come il browser con method="dialog": se nessun controllo lo impedisce, si chiude. */
    const confermaDialogo = async () => {
        let impedito = false;
        await formDialogo.dispatch('submit', { preventDefault: () => { impedito = true; } });
        if (impedito) return false;
        dialogo.returnValue = 'conferma';
        dialogo.open = false;
        await dialogo.dispatch('close');
        return true;
    };
    return { sezione, form, lista, esito, dialogo, titolo, testo, campiDialogo, conferma, confermaDialogo, chiamate,
        nomeInLinea, servi: nuovo => { elenco = nuovo; } };
}

const PORTATILE = { id: 'p1', etichetta: 'Portatile', creataIl: '2026-12-02T09:00:00Z', ultimoUsoIl: null };

test('l’avvio della dashboard collega ogni sezione delle passkey della pagina; importare il modulo non fa nulla',
    async t => {
        const p = pagina(t, { passkey: [PORTATILE] });
        assert.equal(p.lista.children.length, 0, 'il modulo è già importato e la sezione non è collegata');

        collegaPasskeyDellaPagina({ querySelectorAll: selettore => (selettore === '[data-passkey-account]' ? [p.sezione] : []) });
        await attendiGiri(10);
        assert.equal(p.lista.children.length, 1);
    });

test('l’elenco mostra nome, descrizione e le azioni Rinomina ed Elimina per ogni passkey', async t => {
    const p = pagina(t, { passkey: [PORTATILE] });

    await collegaPasskeyAccount(p.sezione);

    const [riga] = p.lista.children;
    assert.equal(riga.querySelector('strong').textContent, 'Portatile');
    assert.match(riga.querySelector('.picus-meta').textContent, /^Aggiunta il 2 dic 2026 · mai usata$/);
    assert.deepEqual(riga.querySelectorAll('button').map(b => b.getAttribute('aria-label')),
        ['Rinomina la passkey Portatile', 'Elimina la passkey Portatile']);
    assert.equal(p.sezione.querySelector('[data-passkey-vuoto]').hidden, true);
});

test('impostazioni del Banco: senza nome nel modulo nessuna finestra e il messaggio accanto al campo', async t => {
    const p = pagina(t, { inLinea: true });
    await collegaPasskeyAccount(p.sezione);
    p.nomeInLinea.input.value = '   ';

    await p.form.dispatch('submit');

    assert.notEqual(p.dialogo.open, true);
    assert.equal(p.nomeInLinea.input.getAttribute('aria-invalid'), 'true');
    assert.deepEqual(p.nomeInLinea.etichetta.querySelectorAll('.picus-errore').map(e => e.textContent), [NOME_MANCANTE]);
    assert.equal(p.chiamate.filter(c => c.metodo !== 'GET').length, 0);
});

test('profilo: «Aggiungi passkey» chiede il nome nella finestra e non prosegue senza', async t => {
    const p = pagina(t);
    await collegaPasskeyAccount(p.sezione);

    const invio = p.form.dispatch('submit');
    await prossimoGiro();
    assert.equal(p.dialogo.open, true);
    assert.equal(p.titolo.textContent, 'Aggiungere una passkey?');
    assert.equal(p.testo.textContent, 'Dopo la password la confermi con impronta, volto o PIN del dispositivo.');
    assert.equal(p.testo.hidden, false);
    assert.deepEqual([p.conferma.textContent, p.conferma.classList.contains('btn-primary')], ['Continua', true]);
    assert.equal(p.campiDialogo.etichetta.etichetta.hidden, false);
    assert.equal(p.campiDialogo.password.input.disabled, false);

    p.campiDialogo.password.input.value = 'Password-1';
    assert.equal(await p.confermaDialogo(), false, 'senza nome la finestra resta aperta');
    assert.deepEqual(p.campiDialogo.etichetta.etichetta.querySelectorAll('.picus-errore').map(e => e.textContent),
        [NOME_MANCANTE]);

    await p.dialogo.close();
    await invio;
    assert.equal(p.chiamate.filter(c => c.metodo !== 'GET').length, 0);
});

test('Aggiungi passkey annullata nel browser: testo semplice, senza riquadro verde né rosso', async t => {
    const p = pagina(t, { inLinea: true });
    const annullata = Object.assign(new Error('annullata'), { name: 'NotAllowedError' });
    sostituisciGlobale(t, 'navigator', { credentials: { create: async () => { throw annullata; } } });
    await collegaPasskeyAccount(p.sezione);
    p.nomeInLinea.input.value = 'Telefono';

    const invio = p.form.dispatch('submit');
    await prossimoGiro();
    p.campiDialogo.password.input.value = 'Password-1';
    await p.confermaDialogo();
    await invio;
    await attendiGiri(10);

    assert.equal(p.esito.textContent, 'Operazione annullata. Puoi riprovare o usare la password.');
    assert.equal(p.esito.classList.contains('picus-riuscito'), false, 'un annullamento non è una conferma');
    assert.equal(p.esito.classList.contains('picus-errore'), false, 'e nemmeno un errore');
    assert.equal(p.chiamate.some(c => c.url.endsWith('/registrazione/conferma')), false);
});

test('Rinomina: la finestra parte dal nome attuale, salva senza password e rilegge l’elenco', async t => {
    const p = pagina(t, { passkey: [PORTATILE] });
    await collegaPasskeyAccount(p.sezione);
    const [rinomina] = p.lista.children[0].querySelectorAll('button');

    rinomina.dispatchEvent({ type: 'click' });
    await prossimoGiro();
    assert.equal(p.titolo.textContent, 'Rinomina la passkey');
    assert.equal(p.testo.hidden, true, 'cambiare nome non ha conseguenze da spiegare');
    assert.equal(p.campiDialogo.etichetta.input.value, 'Portatile');
    assert.equal(p.campiDialogo.password.input.disabled, true, 'cambiare nome non chiede la password');

    p.campiDialogo.etichetta.input.value = '  Portatile dell’ufficio ';
    assert.equal(await p.confermaDialogo(), true);
    await attendiGiri(6);

    assert.deepEqual(p.chiamate.filter(c => c.metodo === 'PUT'),
        [{ metodo: 'PUT', url: '/api/utenze/passkey/p1/etichetta', corpo: { etichetta: 'Portatile dell’ufficio' } }]);
    assert.equal(p.lista.children[0].querySelector('strong').textContent, 'Portatile dell’ufficio');
    assert.equal(p.esito.textContent, '', 'il nome nuovo si vede nell’elenco: nessun messaggio');
    assert.equal(globalThis.document.activeElement, p.lista.children[0].querySelectorAll('button')[0],
        'il fuoco torna su «Rinomina» della stessa passkey, nella riga riletta');
});

test('impostazioni del Banco: la finestra chiede solo la password e nel titolo c’è il nome scritto sopra l’elenco', async t => {
    const p = pagina(t, { inLinea: true });
    await collegaPasskeyAccount(p.sezione);
    p.nomeInLinea.input.value = ' Telefono di Anna ';

    const invio = p.form.dispatch('submit');
    await prossimoGiro();
    assert.equal(p.dialogo.open, true);
    assert.equal(p.titolo.textContent, 'Aggiungere la passkey «Telefono di Anna»?');
    assert.equal(p.campiDialogo.etichetta.etichetta.hidden, true, 'il nome è già nel modulo');
    assert.equal(p.campiDialogo.password.input.disabled, false);

    await p.dialogo.close();
    await invio;
    assert.equal(p.chiamate.filter(c => c.metodo !== 'GET').length, 0, '«Indietro» non registra nulla');
});

test('Elimina: domanda con il nome, conseguenze, password richiesta e pulsante rosso; «Indietro» non elimina', async t => {
    const p = pagina(t, { passkey: [PORTATILE] });
    await collegaPasskeyAccount(p.sezione);
    const [, elimina] = p.lista.children[0].querySelectorAll('button');

    elimina.dispatchEvent({ type: 'click' });
    await prossimoGiro();
    assert.equal(p.titolo.textContent, 'Eliminare la passkey «Portatile»?');
    assert.equal(p.testo.textContent,
        'Questa passkey non potrà più essere usata per accedere. Le altre sessioni del tuo account verranno chiuse.');
    assert.equal(p.campiDialogo.etichetta.etichetta.hidden, true);
    assert.equal(p.campiDialogo.password.input.disabled, false);
    assert.deepEqual([p.conferma.textContent, p.conferma.classList.contains('btn-danger'),
        p.conferma.classList.contains('btn-primary')], ['Elimina', true, false]);

    assert.equal(await p.confermaDialogo(), false, 'senza password la finestra resta aperta');
    await p.dialogo.close();
    await attendiGiri(6);
    assert.equal(p.chiamate.filter(c => c.metodo !== 'GET').length, 0);
});

test('Elimina con la password: la riga sparisce senza messaggio e il fuoco torna su «Aggiungi passkey»', async t => {
    const p = pagina(t, { passkey: [PORTATILE] });
    await collegaPasskeyAccount(p.sezione);
    const [, elimina] = p.lista.children[0].querySelectorAll('button');

    elimina.dispatchEvent({ type: 'click' });
    await prossimoGiro();
    p.campiDialogo.password.input.value = 'Password-1';
    assert.equal(await p.confermaDialogo(), true);
    await attendiGiri(6);

    assert.deepEqual(p.chiamate.filter(c => c.metodo === 'POST'),
        [{ metodo: 'POST', url: '/api/utenze/passkey/p1/rimozione', corpo: { password: 'Password-1' } }]);
    assert.equal(p.lista.children.length, 0);
    assert.equal(p.sezione.querySelector('[data-passkey-vuoto]').hidden, false);
    assert.equal(p.esito.textContent, '', 'né «Passkey eliminata.» né l’attesa restano accanto alla sezione');
    assert.equal(globalThis.document.activeElement?.textContent, 'Aggiungi passkey');
    assert.equal(p.campiDialogo.password.input.value, '', 'la finestra chiusa non tiene la password');
});

test('una passkey aggiunta da un altro dispositivo compare da sola; con la finestra aperta l’elenco resta com’è', async t => {
    const p = pagina(t, { passkey: [PORTATILE] });
    const iscrizioni = [];
    await collegaPasskeyAccount(p.sezione, {
        segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
    });
    assert.deepEqual(iscrizioni.map(({ argomento }) => argomento), ['utenze']);
    const [{ aggiorna }] = iscrizioni;

    p.servi([PORTATILE, { ...PORTATILE, id: 'p2', etichetta: 'Telefono' }]);
    await aggiorna({ automatica: true, segnale: true });
    assert.deepEqual(p.lista.children.map(riga => riga.querySelector('strong').textContent), ['Portatile', 'Telefono']);
    assert.equal(p.esito.textContent, '', 'la rilettura automatica non scrive messaggi');

    p.dialogo.open = true;
    const letture = p.chiamate.length;
    p.servi([]);
    await aggiorna({ automatica: true, segnale: true });
    assert.equal(p.chiamate.length, letture, 'con la finestra aperta non si rilegge');
    assert.equal(p.lista.children.length, 2);
});

/** Sezione collegata con l'unica iscrizione agli aggiornamenti, da chiamare a mano come farebbe un segnale. */
async function seguita(t) {
    const p = pagina(t, { passkey: [PORTATILE] });
    let aggiorna;
    await collegaPasskeyAccount(p.sezione, { segui: (_, funzione) => { aggiorna = funzione; return () => {}; } });
    const letture = () => p.chiamate.filter(c => c.metodo === 'GET').length;
    return { ...p, letture, segnale: () => aggiorna({ automatica: true, segnale: true }) };
}

const TELEFONO = { ...PORTATILE, id: 'p2', etichetta: 'Telefono' };
const etichette = p => p.lista.children.map(riga => riga.querySelector('strong').textContent);

test('Rinomina annullata: la passkey aggiunta altrove mentre la finestra era aperta compare alla chiusura', async t => {
    const p = await seguita(t);
    const prima = p.letture();
    const [rinomina] = p.lista.children[0].querySelectorAll('button');
    rinomina.dispatchEvent({ type: 'click' });
    await prossimoGiro();

    p.servi([PORTATILE, TELEFONO]);
    await p.segnale();
    assert.equal(p.letture(), prima, 'con la finestra aperta non si rilegge');

    await p.dialogo.close();
    await attendiGiri(6);
    assert.equal(p.letture(), prima + 1, 'una sola lettura alla chiusura');
    assert.deepEqual(etichette(p), ['Portatile', 'Telefono']);
    assert.equal(globalThis.document.activeElement, p.lista.children[0].querySelectorAll('button')[0],
        'il fuoco torna su «Rinomina» della stessa passkey, nella riga riletta');
});

test('una risposta arrivata con la finestra aperta non si perde: si rilegge quando la finestra si chiude', async t => {
    const p = await seguita(t);
    const prima = p.letture();
    p.servi([PORTATILE, TELEFONO]);
    const lettura = p.segnale();
    const [, elimina] = p.lista.children[0].querySelectorAll('button');
    elimina.dispatchEvent({ type: 'click' });
    await lettura;
    assert.deepEqual(etichette(p), ['Portatile'], 'la risposta arrivata a finestra aperta non cambia l’elenco');

    await p.dialogo.close();
    await attendiGiri(6);
    assert.equal(p.letture(), prima + 2);
    assert.deepEqual(etichette(p), ['Portatile', 'Telefono']);
    assert.equal(globalThis.document.activeElement, p.lista.children[0].querySelectorAll('button')[1],
        'il fuoco torna su «Elimina» della stessa passkey');
});

test('Rinomina salvata: il segnale arrivato a finestra aperta non aggiunge una seconda lettura', async t => {
    const p = await seguita(t);
    const prima = p.letture();
    const [rinomina] = p.lista.children[0].querySelectorAll('button');
    rinomina.dispatchEvent({ type: 'click' });
    await prossimoGiro();
    p.servi([PORTATILE, TELEFONO]);
    await p.segnale();

    p.campiDialogo.etichetta.input.value = 'Portatile dell’ufficio';
    assert.equal(await p.confermaDialogo(), true);
    await attendiGiri(6);
    assert.equal(p.letture(), prima + 1, 'l’elenco riletto dopo il salvataggio basta');
    assert.deepEqual(etichette(p), ['Portatile dell’ufficio', 'Telefono']);
});

test('una lettura automatica partita prima di Rinomina e arrivata dopo non riporta il nome vecchio', async t => {
    const p = await seguita(t);
    const fetchVero = globalThis.fetch;
    const lettaPrima = rispostaInSospeso();
    let rispostaVecchia = null;
    sostituisciGlobale(t, 'fetch', async (url, opzioni = {}) => {
        const risposta = await fetchVero(url, opzioni);
        if ((opzioni.method ?? 'GET') !== 'GET' || url !== ELENCO || rispostaVecchia) return risposta;
        rispostaVecchia = risposta;
        return lettaPrima.risposta;
    });
    const vecchia = p.segnale();
    await attendiGiri(6);
    assert.ok(rispostaVecchia, 'la lettura automatica è partita e aspetta');

    const [rinomina] = p.lista.children[0].querySelectorAll('button');
    rinomina.dispatchEvent({ type: 'click' });
    await prossimoGiro();
    p.campiDialogo.etichetta.input.value = 'Portatile dell’ufficio';
    assert.equal(await p.confermaDialogo(), true);
    await attendiGiri(6);
    assert.deepEqual(etichette(p), ['Portatile dell’ufficio']);

    lettaPrima.consegna(rispostaVecchia);
    await vecchia;
    await attendiGiri(6);
    assert.deepEqual(etichette(p), ['Portatile dell’ufficio'], 'la risposta superata non cambia l’elenco');
    assert.equal(p.esito.textContent, '', 'nessun messaggio per la lettura scartata');
    assert.equal(globalThis.document.activeElement, p.lista.children[0].querySelectorAll('button')[0],
        'il fuoco resta su «Rinomina» della stessa passkey');
});
