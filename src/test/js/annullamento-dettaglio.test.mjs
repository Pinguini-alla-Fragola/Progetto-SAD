/**
 * #171, criterio 4: conferma dell'annullamento dalla schermata di dettaglio, con motivo facoltativo
 * in Creata e obbligatorio negli altri stati (US #54). Integra annullamento-richiesta.test.mjs, che
 * copre il markup iniziale, la chiusura della conferma, il corpo JSON e l'errore 409.
 *
 * Il modulo dettaglio-richiesta.js, o pagina-richiesta.js che lo avvia come nella pagina servita, gira su un DOM minimo; fetch è sostituito per ogni test e le
 * chiamate al comando vengono registrate, così ogni caso verifica anche che cosa parte verso il server.
 *
 * La finestra di conferma è un <dialog> nativo: nel browser il pulsante premuto, di tipo submit dentro
 * un form[method="dialog"], chiude la finestra con il proprio value come returnValue. Il DOM minimo non
 * esegue questo comportamento, quindi chiudiConferma ne verifica il contratto (form, metodo, tipo e
 * valore del pulsante) e poi lo riproduce con il valore letto dal pulsante, non con un valore scelto
 * dal test.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';

const ANNULLAMENTO = '/api/richieste/req-171/annullamento';
const MOTIVO_OBBLIGATORIO = 'Motivo obbligatorio';
const MOTIVO_TROPPO_LUNGO = 'Il motivo può contenere al massimo 500 caratteri';
const TEMPLATE_DETTAGLIO = new URL('../../main/resources/templates/richieste/dettaglio.html', import.meta.url);

/**
 * Prepara il dettaglio con il form di annullamento e avvia il modulo.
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
        ['form-annullamento', new NodoFinto('form', { id: 'form-annullamento' })],
        ['campi-annullamento', new NodoFinto('fieldset', { id: 'campi-annullamento' })],
        ['annullamento-motivo', new NodoFinto('textarea', { id: 'annullamento-motivo' })],
        ['errore-annullamento-motivo', new NodoFinto('p', { id: 'errore-annullamento-motivo' })],
        ['annulla-richiesta', new NodoFinto('button', { id: 'annulla-richiesta' })],
        ['annullamento-rileggi', new NodoFinto('a', { id: 'annullamento-rileggi' })],
        ['esito-annullamento', new NodoFinto('p', { id: 'esito-annullamento' })]
    ]);
    const contenuto = nodi.get('contenuto');
    // Pagina vista dalla OPT richiedente: gli altri moduli avviati dal bootstrap riguardano solo il Banco.
    contenuto.dataset = {
        richiestaId: 'req-171', stato: 'IN_PROGRAMMAZIONE', banco: 'false',
        misura: 'M01 · Accoglienza', opt: 'OPT Alfa'
    };
    nodi.get('form-annullamento').dataset = { motivoObbligatorio: String(motivoObbligatorio) };
    for (const id of ['campi-annullamento', 'annullamento-motivo', 'annulla-richiesta']) {
        nodi.get(id).disabled = true;
    }
    nodi.get('annullamento-rileggi').hidden = true;

    let ricaricata = false;
    const body = new NodoFinto('body');
    const doc = {
        body,
        activeElement: null,
        addEventListener() {},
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
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        if (url === '/api/auth/csrf') {
            return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-171' });
        }
        invii.push({ url, opzioni });
        return risposta(opzioni);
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
        form: nodi.get('form-annullamento'),
        campi: nodi.get('campi-annullamento'),
        motivo: nodi.get('annullamento-motivo'),
        errore: nodi.get('errore-annullamento-motivo'),
        pulsante: nodi.get('annulla-richiesta'),
        rileggi: nodi.get('annullamento-rileggi'),
        esito: nodi.get('esito-annullamento'),
        ricaricata: () => ricaricata,
        dialogAperti: () => body.children.filter(nodo => nodo.tagName === 'DIALOG'),
        invia: () => nodi.get('form-annullamento').dispatch('submit', { preventDefault() {} }),
        chiudiConferma: async scelta => {
            const dialog = doc._dialog;
            assert.ok(dialog, 'la finestra di conferma deve essere aperta');
            assert.equal(dialog.tagName, 'DIALOG');
            assert.equal(dialog.open, true, 'la finestra è aperta come modale');
            const formDialog = dialog.querySelector('form');
            assert.ok(formDialog, 'i pulsanti stanno in un form della finestra');
            assert.equal(formDialog.method, 'dialog', 'solo form[method="dialog"] chiude la finestra con il pulsante premuto');
            const pulsante = formDialog.querySelectorAll('button').find(b => b.value === scelta);
            assert.ok(pulsante, `pulsante con value="${scelta}" nel form della finestra`);
            assert.equal(pulsante.type, 'submit', 'il pulsante invia il form della finestra');
            // Comportamento nativo del browser: il submit chiude il dialog con il value del pulsante.
            dialog.returnValue = pulsante.value;
            dialog.open = false;
            await dialog.dispatch('close');
        }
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

/**
 * Invio che deve fermarsi prima della conferma. Se la conferma si apre comunque, la chiude senza
 * confermare e fa fallire il test, invece di lasciarlo in attesa.
 */
async function inviaBloccato(ui) {
    const invio = ui.invia();
    if (ui.doc._dialog) {
        await ui.chiudiConferma('annulla');
        await invio;
        assert.fail(`si è aperta la conferma con il motivo ${JSON.stringify(ui.motivo.value.slice(0, 20))}`);
    }
    await invio;
}

/** Invio completo: apre la conferma, conferma e attende la fine del gestore. */
async function inviaEConferma(ui) {
    const invio = ui.invia();
    await ui.chiudiConferma('conferma');
    await invio;
}

function assertControlliAttivi(ui) {
    assert.equal(ui.campi.disabled, false);
    assert.equal(ui.motivo.disabled, false);
    assert.equal(ui.pulsante.disabled, false);
}

// ------------------------------------------------------------------ avvio dalla pagina servita

test('il template del dettaglio carica il modulo e fornisce il contenitore da cui si avvia', () => {
    const html = readFileSync(TEMPLATE_DETTAGLIO, 'utf8');
    assert.match(html, /<script th:src="@\{\/js\/pagina-richiesta\.js\}" type="module"><\/script>/);
    const ingresso = readFileSync(new URL('../../main/resources/static/js/pagina-richiesta.js', import.meta.url), 'utf8');
    assert.match(ingresso, /avviaPagina\([^)]*\bavviaDettaglioRichiesta\b/);
    assert.match(html, /<main id="contenuto"[^>]*data-richiesta-id=\$\{richiestaId\}/);
    assert.match(html, /dettaglio-parti :: annullamento\(/);
});

test('caricato come nella pagina, il modulo abilita il form e il submit apre la conferma fino al POST', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true, avvioDaPagina: true });

    // Nessuna chiamata manuale: è il modulo d'ingresso della pagina ad agganciare il gestore e sbloccare i controlli.
    assertControlliAttivi(ui);
    ui.motivo.value = 'Motivo sintetico dalla pagina';
    const invio = ui.invia();
    assert.equal(ui.dialogAperti().length, 1, 'il submit del form apre la conferma');
    await ui.chiudiConferma('conferma');
    await invio;

    assert.equal(ui.invii.length, 1);
    assert.equal(ui.invii[0].url, ANNULLAMENTO);
    assert.deepEqual(JSON.parse(ui.invii[0].opzioni.body), { motivo: 'Motivo sintetico dalla pagina' });
    assert.equal(ui.ricaricata(), true);
});

// ------------------------------------------------------------------ motivo obbligatorio

test('motivo obbligatorio: un motivo vuoto o di soli spazi blocca l\'invio prima della conferma', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });
    assertControlliAttivi(ui);

    for (const valore of ['', '   ', '  ', '\n\t ']) {
        ui.motivo.value = valore;
        await inviaBloccato(ui);

        assert.equal(ui.doc._dialog, undefined, `nessuna conferma per ${JSON.stringify(valore)}`);
        assert.equal(ui.invii.length, 0, 'nessun comando inviato al server');
        assert.equal(ui.errore.textContent, MOTIVO_OBBLIGATORIO);
        assert.equal(ui.motivo.getAttribute('aria-invalid'), 'true');
        assert.equal(ui.doc.activeElement, ui.motivo, 'il focus torna sul campo da correggere');
        assert.equal(ui.motivo.value, valore, 'il testo inserito non viene toccato');
        assertControlliAttivi(ui);
    }
    assert.equal(ui.ricaricata(), false);
});

test('motivo obbligatorio: con un motivo valido si apre la conferma e il motivo viaggia nel corpo JSON', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });
    ui.motivo.value = 'Evento sintetico non più necessario';

    await inviaEConferma(ui);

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
    ui.motivo.value = '';
    await inviaBloccato(ui);
    assert.equal(ui.errore.textContent, MOTIVO_OBBLIGATORIO);

    ui.motivo.value = 'M';
    await ui.motivo.dispatch('input');

    assert.equal(ui.motivo.hasAttribute('aria-invalid'), false);
    assert.equal(ui.errore.textContent, '');
});

// ------------------------------------------------------------------ motivo facoltativo (Creata)

for (const valore of ['', '    ']) {
    test(`motivo facoltativo: senza motivo [${JSON.stringify(valore)}] si conferma e parte un POST senza corpo`, async t => {
        const ui = await preparaDettaglio(t, { motivoObbligatorio: false });
        ui.motivo.value = valore;

        const invio = ui.invia();
        assert.equal(ui.dialogAperti().length, 1, 'la conferma è chiesta anche senza motivo');
        assert.equal(ui.errore.textContent, '');
        await ui.chiudiConferma('conferma');
        await invio;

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
    ui.motivo.value = 'Richiesta inviata per errore';

    await inviaEConferma(ui);

    assert.deepEqual(JSON.parse(ui.invii[0].opzioni.body), { motivo: 'Richiesta inviata per errore' });
});

// ------------------------------------------------------------------ limite di 500 caratteri

for (const motivoObbligatorio of [true, false]) {
    test(`limite del motivo (obbligatorio=${motivoObbligatorio}): 501 caratteri bloccati, 500 inviati`, async t => {
        const ui = await preparaDettaglio(t, { motivoObbligatorio });

        ui.motivo.value = 'a'.repeat(501);
        await inviaBloccato(ui);
        assert.equal(ui.doc._dialog, undefined);
        assert.equal(ui.invii.length, 0);
        assert.equal(ui.errore.textContent, MOTIVO_TROPPO_LUNGO);
        assert.equal(ui.motivo.getAttribute('aria-invalid'), 'true');

        ui.motivo.value = 'à'.repeat(500);
        await inviaEConferma(ui);
        assert.equal(ui.invii.length, 1);
        assert.equal(JSON.parse(ui.invii[0].opzioni.body).motivo, 'à'.repeat(500));
    });
}

// ------------------------------------------------------------------ conferma

test('la conferma descrive un\'operazione pericolosa e chiuderla non invia nulla', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });
    ui.motivo.value = 'Motivo sintetico';

    const invio = ui.invia();
    const [dialog] = ui.dialogAperti();
    const testi = dialog.discendenti().map(nodo => nodo.textContent);
    assert.ok(testi.includes('Annullare la richiesta?'));
    assert.ok(testi.includes('M01 · Accoglienza · OPT Alfa'), 'la conferma identifica la pratica');
    const pulsanti = dialog.querySelectorAll('button');
    const conferma = pulsanti.find(p => p.value === 'conferma');
    const rinuncia = pulsanti.find(p => p.value === 'annulla');
    assert.equal(conferma.textContent, 'Conferma annullamento');
    assert.ok(conferma.classList.contains('btn-danger'));
    assert.equal(rinuncia.autofocus, true, 'il focus iniziale è sull\'uscita senza conseguenze');
    assert.equal(ui.campi.disabled, true, 'i controlli restano bloccati mentre la conferma è aperta');

    await ui.chiudiConferma('annulla');
    await invio;

    assert.equal(ui.invii.length, 0);
    assert.equal(ui.dialogAperti().length, 0, 'la finestra viene rimossa');
    assert.equal(ui.motivo.value, 'Motivo sintetico');
    assert.equal(ui.doc.activeElement, ui.pulsante);
    assertControlliAttivi(ui);
});

test('mentre la conferma è aperta un secondo invio è ignorato: una sola finestra e un solo comando', async t => {
    const ui = await preparaDettaglio(t, { motivoObbligatorio: true });
    ui.motivo.value = 'Motivo sintetico';

    const primo = ui.invia();
    await ui.invia();
    assert.equal(ui.dialogAperti().length, 1);

    await ui.chiudiConferma('conferma');
    await primo;
    assert.equal(ui.invii.length, 1);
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
    ui.motivo.value = 'Motivo sintetico';

    await inviaEConferma(ui);

    assert.equal(ui.ricaricata(), false);
    assert.equal(ui.errore.textContent, 'Usa testo semplice per il motivo');
    assert.equal(ui.motivo.getAttribute('aria-invalid'), 'true');
    assert.equal(ui.doc.activeElement, ui.motivo);
    assert.equal(ui.esito.textContent, 'Controlla i campi della richiesta');
    assert.ok(ui.esito.classList.contains('picus-errore'));
    assert.equal(ui.motivo.value, 'Motivo sintetico');
    assert.equal(ui.rileggi.hidden, false);
    assertControlliAttivi(ui);
});

test('un 401 segnala la sessione terminata e offre di accedere di nuovo', async t => {
    const ui = await preparaDettaglio(t, {
        motivoObbligatorio: false,
        risposta: () => new Response(null, { status: 401 })
    });

    await inviaEConferma(ui);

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
    ui.motivo.value = 'Motivo sintetico';

    await inviaEConferma(ui);

    assert.equal(ui.ricaricata(), false);
    assert.equal(ui.esito.textContent,
        'Connessione interrotta. Verifica lo stato corrente della pratica prima di riprovare.');
    assert.equal(ui.doc.activeElement, ui.esito);
    assert.equal(ui.motivo.value, 'Motivo sintetico');
    assert.equal(ui.rileggi.hidden, false);
    assertControlliAttivi(ui);
});
