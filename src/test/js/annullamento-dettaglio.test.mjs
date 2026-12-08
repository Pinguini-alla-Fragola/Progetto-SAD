/**
 * #171, criterio 4: annullamento dalla schermata di dettaglio, con motivo facoltativo in Creata e obbligatorio negli
 * altri stati (US #54). La voce «Annulla la richiesta» (#menu-annulla) apre il dialog #dialogo-annullamento con il
 * motivo; «Annulla la richiesta» nel dialog invia subito, senza una seconda conferma. Integra
 * annullamento-richiesta.test.mjs, che copre il markup iniziale, il corpo JSON e l'errore 409.
 *
 * Il modulo dettaglio-richiesta.js, o pagina-richiesta.js che lo avvia come nella pagina servita, gira su un DOM
 * minimo; fetch è sostituito per ogni test e le chiamate al comando vengono registrate, così ogni caso verifica anche
 * che cosa parte verso il server.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';

const ANNULLAMENTO = '/api/richieste/req-171/annullamento';
const MOTIVO_OBBLIGATORIO = 'Motivo obbligatorio';
const MOTIVO_TROPPO_LUNGO = 'Il motivo può contenere al massimo 500 caratteri';
const TEMPLATE = nome => new URL(`../../main/resources/templates/richieste/${nome}.html`, import.meta.url);

/**
 * Prepara il dettaglio con la voce di menu, il dialog e il form di annullamento, poi avvia il modulo.
 *
 * @param motivoObbligatorio valore di data-motivo-obbligatorio, come lo scrive il server
 * @param risposta funzione che restituisce la Response del comando (o lancia un errore di rete)
 * @param avvioDaPagina se vero si importa pagina-richiesta.js, che avvia il dettaglio come nella pagina servita;
 *        altrimenti il test chiama avviaAnnullamentoRichiesta
 */
async function preparaDettaglio(t, {
    motivoObbligatorio,
    risposta = () => Response.json({ id: 'req-171', stato: 'ANNULLATA' }),
    avvioDaPagina = false
}) {
    const nodi = new Map([
        ['contenuto', new NodoFinto('main', { id: 'contenuto' })],
        ['menu-annulla', new NodoFinto('button', { id: 'menu-annulla' })],
        ['dialogo-annullamento', new NodoFinto('dialog', { id: 'dialogo-annullamento' })],
        ['form-annullamento', new NodoFinto('form', { id: 'form-annullamento' })],
        ['campi-annullamento', new NodoFinto('fieldset', { id: 'campi-annullamento' })],
        ['annullamento-motivo', new NodoFinto('textarea', { id: 'annullamento-motivo' })],
        ['errore-annullamento-motivo', new NodoFinto('p', { id: 'errore-annullamento-motivo' })],
        ['annullamento-indietro', new NodoFinto('button', { id: 'annullamento-indietro' })],
        ['annulla-richiesta', new NodoFinto('button', { id: 'annulla-richiesta' })],
        ['annullamento-rileggi', new NodoFinto('a', { id: 'annullamento-rileggi' })],
        ['esito-annullamento', new NodoFinto('p', { id: 'esito-annullamento' })]
    ]);
    const contenuto = nodi.get('contenuto');
    // Pagina vista dalla OPT richiedente: gli altri moduli avviati dal bootstrap riguardano solo il Banco.
    contenuto.dataset = { richiestaId: 'req-171', stato: 'IN_PROGRAMMAZIONE', banco: 'false', misura: 'M01 · Accoglienza' };
    nodi.get('form-annullamento').dataset = { motivoObbligatorio: String(motivoObbligatorio) };
    for (const id of ['campi-annullamento', 'annullamento-motivo', 'annulla-richiesta']) {
        nodi.get(id).disabled = true;
    }
    nodi.get('annullamento-rileggi').hidden = true;
    const dialogo = nodi.get('dialogo-annullamento');
    dialogo.open = false;
    dialogo.close = () => { dialogo.open = false; };

    let ricaricata = false;
    const body = new NodoFinto('body');
    const doc = {
        body,
        activeElement: null,
        addEventListener() {},
        querySelector: () => null,
        querySelectorAll: () => [],
        getElementById: id => nodi.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    };
    const documentoPrecedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const locationPrecedente = Object.getOwnPropertyDescriptor(globalThis, 'location');
    Object.defineProperty(globalThis, 'document', { value: doc, configurable: true });
    Object.defineProperty(globalThis, 'location', { value: { reload() { ricaricata = true; } }, configurable: true });
    t.after(() => {
        if (documentoPrecedente) Object.defineProperty(globalThis, 'document', documentoPrecedente);
        else delete globalThis.document;
        if (locationPrecedente) Object.defineProperty(globalThis, 'location', locationPrecedente);
        else delete globalThis.location;
    });

    const invii = [];
    let rispondi = risposta;
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        if (url === '/api/auth/csrf') {
            return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-171' });
        }
        invii.push({ url, opzioni });
        return rispondi(opzioni);
    });

    if (avvioDaPagina) await avviaComeLaPagina(t);
    else {
        const { avviaAnnullamentoRichiesta } = await import(
            '../../main/resources/static/js/dettaglio-richiesta.js?test171=' + Math.random()
        );
        avviaAnnullamentoRichiesta(contenuto);
    }

    return {
        doc,
        invii,
        dialogo,
        campi: nodi.get('campi-annullamento'),
        motivo: nodi.get('annullamento-motivo'),
        errore: nodi.get('errore-annullamento-motivo'),
        indietro: nodi.get('annullamento-indietro'),
        pulsante: nodi.get('annulla-richiesta'),
        rileggi: nodi.get('annullamento-rileggi'),
        esito: nodi.get('esito-annullamento'),
        ricaricata: () => ricaricata,
        cambiaRisposta: nuova => { rispondi = nuova; },
        apri: () => nodi.get('menu-annulla').dispatch('click'),
        invia: () => nodi.get('form-annullamento').dispatch('submit', { preventDefault() {} })
    };
}

/**
 * Importa il modulo d'ingresso della pagina, che avvia tutte le sue parti. Il DOM minimo non ha window né gli
 * osservatori del browser: bastano sostituti che non fanno nulla, perché la pagina di prova non ha campi di testo
 * né menu. Nessuna parte deve fallire l'avvio.
 */
async function avviaComeLaPagina(t) {
    const globali = ['window', 'ResizeObserver', 'MutationObserver'];
    const precedenti = globali.map(nome => Object.getOwnPropertyDescriptor(globalThis, nome));
    const Osservatore = class { observe() {} unobserve() {} disconnect() {} };
    Object.defineProperty(globalThis, 'window', { value: { addEventListener() {} }, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'ResizeObserver', { value: Osservatore, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'MutationObserver', { value: Osservatore, configurable: true, writable: true });
    t.after(() => globali.forEach((nome, i) => {
        if (precedenti[i]) Object.defineProperty(globalThis, nome, precedenti[i]);
        else delete globalThis[nome];
    }));
    const errori = t.mock.method(console, 'error', () => {});
    await import('../../main/resources/static/js/pagina-richiesta.js?test171=' + Math.random());
    // avviaPagina registra i guasti dopo che tutte le parti hanno risposto: si lascia finire il giro.
    await new Promise(resolve => setTimeout(resolve, 0));
    assert.deepEqual(errori.mock.calls.map(({ arguments: [messaggio] }) => messaggio), [], 'ogni parte della pagina si avvia');
}

/** Apre il dialog, scrive il motivo e invia. */
async function annulla(ui, motivo) {
    await ui.apri();
    ui.motivo.value = motivo;
    await ui.invia();
}

function assertControlliAttivi(ui) {
    assert.equal(ui.campi.disabled, false);
    assert.equal(ui.motivo.disabled, false);
    assert.equal(ui.pulsante.disabled, false);
    assert.equal(ui.indietro.disabled, false);
}

// ------------------------------------------------------------------ avvio dalla pagina servita

// La pagina della OPT titolare (dettaglio-titolare.html) è verificata in dettaglio-titolare.test.mjs.
test('il template del dettaglio carica il modulo e include il dialog dell\'annullamento', () => {
    const html = readFileSync(TEMPLATE('dettaglio'), 'utf8');
    assert.match(html, /<script th:src="@\{\/js\/pagina-richiesta\.js\}" type="module"><\/script>/);
    assert.match(html, /<main id="contenuto"[^>]*\n?[^>]*data-richiesta-id=\$\{richiestaId\}/);
    assert.match(html, /<dialog th:replace="~\{richieste\/dettaglio-parti :: annullamento\}"><\/dialog>/);
    // La voce sta nel menu ⋯ della testata: un solo frammento di dettaglio-parti.html dà l'ingresso del dialog, sia
    // in questa vista sia in quella della OPT titolare, e nessuno dei due template ne scrive una copia.
    const parti = readFileSync(TEMPLATE('dettaglio-parti'), 'utf8');
    const titolare = readFileSync(TEMPLATE('dettaglio-titolare'), 'utf8');
    assert.match(parti, /<button th:fragment="ingressoAnnullamento" id="menu-annulla" class="rischio" type="button" role="menuitem">/,
        'la voce che apre il dialog');
    const usaIngresso = /<button th:replace="~\{richieste\/dettaglio-parti :: ingressoAnnullamento\}"><\/button>/;
    assert.match(parti, usaIngresso, 'la voce del menu della testata di chi coordina o eroga');
    assert.match(titolare, usaIngresso, 'la voce del menu della testata della OPT titolare');
    assert.equal(parti.match(/id="menu-annulla"/g).length, 1, 'un solo identificativo per i due ingressi');
    assert.doesNotMatch(html + titolare, /id="menu-annulla"/, 'nessuna copia della voce nei template delle viste');
    assert.doesNotMatch(parti, /riepilogoPratica/, 'il riepilogo laterale con il secondo ingresso non c\'è più');
});

test('caricato come nella pagina, la voce apre il dialog con il fuoco sul motivo e l\'invio parte senza altre conferme', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true, avvioDaPagina: true });
    const ingresso = readFileSync(new URL('../../main/resources/static/js/pagina-richiesta.js', import.meta.url), 'utf8');
    assert.match(ingresso, /void avviaPagina\([\s\S]*\bavviaDettaglioRichiesta\b[\s\S]*\);/);

    // Nessuna chiamata manuale: è il modulo d'ingresso della pagina ad agganciare il gestore e sbloccare i controlli.
    assertControlliAttivi(ui);
    assert.equal(ui.dialogo.open, false);
    await ui.apri();
    assert.equal(ui.dialogo.open, true, 'la voce apre il dialog come modale');
    assert.equal(ui.doc.activeElement, ui.motivo, 'il fuoco va al motivo');

    ui.motivo.value = 'Motivo sintetico dalla pagina';
    await ui.invia();

    assert.equal(ui.invii.length, 1);
    assert.equal(ui.invii[0].url, ANNULLAMENTO);
    assert.deepEqual(JSON.parse(ui.invii[0].opzioni.body), { motivo: 'Motivo sintetico dalla pagina' });
    assert.equal(ui.doc._dialog, ui.dialogo, 'nessun altro dialog si apre prima del POST');
    assert.equal(ui.ricaricata(), true);
});

// ------------------------------------------------------------------ motivo obbligatorio

test('motivo obbligatorio: un motivo vuoto o di soli spazi blocca l\'invio', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });
    assertControlliAttivi(ui);

    for (const valore of ['', '   ', '  ', '\n\t ']) {
        await annulla(ui, valore);

        assert.equal(ui.invii.length, 0, 'nessun comando inviato al server');
        assert.equal(ui.errore.textContent, MOTIVO_OBBLIGATORIO);
        assert.equal(ui.motivo.getAttribute('aria-invalid'), 'true');
        assert.equal(ui.doc.activeElement, ui.motivo, 'il focus torna sul campo da correggere');
        assert.equal(ui.motivo.value, valore, 'il testo inserito non viene toccato');
        assert.equal(ui.dialogo.open, true, 'il dialog resta aperto');
        assertControlliAttivi(ui);
    }
    assert.equal(ui.ricaricata(), false);
});

test('motivo obbligatorio: con un motivo valido parte il POST con il motivo nel corpo JSON', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });

    await annulla(ui, 'Evento sintetico non più necessario');

    assert.equal(ui.invii.length, 1);
    assert.equal(ui.invii[0].url, ANNULLAMENTO);
    assert.equal(ui.invii[0].opzioni.method, 'POST');
    assert.equal(ui.invii[0].opzioni.headers['Content-Type'], 'application/json');
    assert.equal(ui.invii[0].opzioni.headers['X-CSRF-TOKEN'], 'csrf-171');
    assert.deepEqual(JSON.parse(ui.invii[0].opzioni.body), { motivo: 'Evento sintetico non più necessario' });
    assert.equal(ui.ricaricata(), true, 'dopo l\'esito positivo la pagina mostra lo stato Annullata');
});

test('dopo l\'errore sul motivo, digitare nel campo toglie la segnalazione', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });
    await annulla(ui, '');
    assert.equal(ui.errore.textContent, MOTIVO_OBBLIGATORIO);

    ui.motivo.value = 'M';
    await ui.motivo.dispatch('input');

    assert.equal(ui.motivo.hasAttribute('aria-invalid'), false);
    assert.equal(ui.errore.textContent, '');
});

// ------------------------------------------------------------------ motivo facoltativo (Creata)

for (const valore of ['', '    ']) {
    test(`motivo facoltativo: senza motivo [${JSON.stringify(valore)}] parte un POST senza corpo`, async t => {
        const ui = await preparaDettaglio(t, { motivoObbligatorio: false });

        await annulla(ui, valore);

        assert.equal(ui.errore.textContent, '');
        assert.equal(ui.invii.length, 1);
        assert.equal(ui.invii[0].url, ANNULLAMENTO);
        assert.equal(ui.invii[0].opzioni.method, 'POST');
        assert.equal(ui.invii[0].opzioni.body, undefined, 'un motivo vuoto non viene inviato');
        assert.equal('Content-Type' in ui.invii[0].opzioni.headers, false);
        assert.equal(ui.ricaricata(), true);
    });
}

test('motivo facoltativo: un motivo indicato viene comunque inviato nel corpo JSON', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: false });

    await annulla(ui, 'Richiesta inviata per errore');

    assert.deepEqual(JSON.parse(ui.invii[0].opzioni.body), { motivo: 'Richiesta inviata per errore' });
});

// ------------------------------------------------------------------ limite di 500 caratteri

for (const motivoObbligatorio of [true, false]) {
    test(`limite del motivo (obbligatorio=${motivoObbligatorio}): 501 caratteri bloccati, 500 inviati`, async t => {
        const ui = await preparaDettaglio(t, { motivoObbligatorio });

        await annulla(ui, 'a'.repeat(501));
        assert.equal(ui.invii.length, 0);
        assert.equal(ui.errore.textContent, MOTIVO_TROPPO_LUNGO);
        assert.equal(ui.motivo.getAttribute('aria-invalid'), 'true');

        ui.motivo.value = 'à'.repeat(500);
        await ui.invia();
        assert.equal(ui.invii.length, 1);
        assert.equal(JSON.parse(ui.invii[0].opzioni.body).motivo, 'à'.repeat(500));
    });
}

// ------------------------------------------------------------------ dialog

test('«Indietro» chiude il dialog senza inviare e conserva il motivo', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });
    await ui.apri();
    ui.motivo.value = 'Motivo sintetico';

    await ui.indietro.dispatch('click');

    assert.equal(ui.dialogo.open, false);
    assert.equal(ui.invii.length, 0);
    assert.equal(ui.motivo.value, 'Motivo sintetico');
});

test('Esc chiude il dialog, ma non mentre l\'annullamento è in volo', async t => {
    let completa;
    const ui = await preparaDettaglio(t, {
        motivoObbligatorio: true,
        risposta: () => new Promise(resolve => { completa = () => resolve(Response.json({ id: 'req-171' })); })
    });
    await ui.apri();
    const libero = { preventDefault: t.mock.fn() };
    await ui.dialogo.dispatch('cancel', libero);
    assert.equal(libero.preventDefault.mock.callCount(), 0, 'a riposo Esc chiude come sempre');

    ui.motivo.value = 'Motivo sintetico';
    const invio = ui.invia();
    await new Promise(resolve => setTimeout(resolve, 0));
    const inVolo = { preventDefault: t.mock.fn() };
    await ui.dialogo.dispatch('cancel', inVolo);
    assert.equal(inVolo.preventDefault.mock.callCount(), 1, 'durante l\'invio Esc non chiude');
    assert.equal(ui.indietro.disabled, true, 'anche «Indietro» aspetta la risposta');
    assert.equal(ui.esito.textContent, 'Annullamento in corso…');

    completa();
    await invio;
    assert.equal(ui.ricaricata(), true);
});

test('un secondo invio mentre il primo è in volo è ignorato: un solo comando', async t => {
    let completa;
    const ui = await preparaDettaglio(t, {
        motivoObbligatorio: true,
        risposta: () => new Promise(resolve => { completa = () => resolve(Response.json({ id: 'req-171' })); })
    });
    await ui.apri();
    ui.motivo.value = 'Motivo sintetico';

    const primo = ui.invia();
    await new Promise(resolve => setTimeout(resolve, 0));
    await ui.invia();
    completa();
    await primo;

    assert.equal(ui.invii.length, 1);
});

test('riaprire il dialog dopo un errore toglie l\'errore e nasconde «Rileggi lo stato corrente»', async t => {
    const ui = await preparaDettaglio(t, {
        motivoObbligatorio: true,
        risposta: () => { throw new TypeError('Failed to fetch'); }
    });
    await annulla(ui, 'Motivo sintetico');
    assert.equal(ui.rileggi.hidden, false);
    await ui.indietro.dispatch('click');

    await ui.apri();

    assert.equal(ui.esito.textContent, '');
    assert.equal(ui.esito.classList.contains('picus-errore'), false);
    assert.equal(ui.rileggi.hidden, true);
    assert.equal(ui.motivo.value, 'Motivo sintetico', 'il motivo scritto resta');
});

// ------------------------------------------------------------------ errori restituiti dal server

test('un 400 sul motivo è mostrato accanto al campo, il motivo resta e si può rileggere lo stato', async t => {
    const ui = await preparaDettaglio(t, {
        motivoObbligatorio: true,
        risposta: () => Response.json({
            codice: 'BAD_REQUEST',
            messaggio: 'Controlla i campi della richiesta',
            campi: { motivo: 'Usa testo semplice per il motivo' }
        }, { status: 400 })
    });

    await annulla(ui, 'Motivo sintetico');

    assert.equal(ui.ricaricata(), false);
    assert.equal(ui.errore.textContent, 'Usa testo semplice per il motivo');
    assert.equal(ui.motivo.getAttribute('aria-invalid'), 'true');
    assert.equal(ui.doc.activeElement, ui.motivo);
    assert.equal(ui.esito.textContent, 'Controlla i campi della richiesta');
    assert.ok(ui.esito.classList.contains('picus-errore'));
    assert.equal(ui.motivo.value, 'Motivo sintetico');
    assert.equal(ui.rileggi.hidden, false);
    assert.equal(ui.dialogo.open, true);
    assertControlliAttivi(ui);
});

test('un 401 segnala la sessione terminata e offre di accedere di nuovo', async t => {
    const ui = await preparaDettaglio(t, {
        motivoObbligatorio: false,
        risposta: () => new Response(null, { status: 401 })
    });

    await annulla(ui, '');

    assert.equal(ui.ricaricata(), false);
    assert.match(ui.esito.textContent, /La sessione è terminata/);
    const accesso = ui.esito.children.find(nodo => nodo.tagName === 'A');
    assert.ok(accesso, 'collegamento per accedere di nuovo');
    assert.equal(accesso.href, '/login');
    assert.equal(ui.rileggi.hidden, false);
    assertControlliAttivi(ui);
});

test('un errore di rete invita a verificare lo stato prima di riprovare e non ricarica la pagina', async t => {
    const ui = await preparaDettaglio(t, {
        motivoObbligatorio: true,
        risposta: () => { throw new TypeError('Failed to fetch'); }
    });

    await annulla(ui, 'Motivo sintetico');

    assert.equal(ui.ricaricata(), false);
    assert.equal(ui.esito.textContent,
        'Connessione interrotta. Verifica lo stato corrente della pratica prima di riprovare.');
    assert.equal(ui.doc.activeElement, ui.esito);
    assert.equal(ui.motivo.value, 'Motivo sintetico');
    assert.equal(ui.rileggi.hidden, false);
    assertControlliAttivi(ui);

    // Dopo l'errore si può riprovare dallo stesso dialog.
    ui.cambiaRisposta(() => Response.json({ id: 'req-171', stato: 'ANNULLATA' }));
    await ui.invia();
    assert.equal(ui.invii.length, 2);
    assert.equal(ui.ricaricata(), true);
});
