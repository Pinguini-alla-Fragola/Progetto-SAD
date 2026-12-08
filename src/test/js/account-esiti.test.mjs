import test from 'node:test';
import assert from 'node:assert/strict';

class FakeNode {
    children = [];
    attributes = new Map();
    dataset = {};
    eventi = {};
    hidden = false;
    disabled = false;
    value = '';
    tabIndex = 0;
    classList = {
        set: new Set(),
        add: (...c) => c.forEach(x => this.classList.set.add(x)),
        remove: (...c) => c.forEach(x => this.classList.set.delete(x)),
        contains: c => this.classList.set.has(c)
    };
    constructor(tag = 'div', className = '') {
        this.tagName = tag.toUpperCase();
        if (className) className.split(/\s+/).forEach(c => this.classList.add(c));
    }
    set className(v) { this.classList.set = new Set(String(v || '').split(/\s+/).filter(Boolean)); }
    get className() { return [...this.classList.set].join(' '); }
    set textContent(v) { this._text = String(v ?? ''); this.children = []; }
    get textContent() { return this.children.length ? this.children.map(c => c.textContent).join('') : (this._text ?? ''); }
    append(...nodes) {
        for (const n of nodes) {
            const node = typeof n === 'string' ? Object.assign(new FakeNode('#text'), { _text: n }) : n;
            node.parentElement = this;
            this.children.push(node);
        }
    }
    add(opt) { this.append(opt); }
    replaceChildren(...nodes) { this.children = []; this._text = ''; this.append(...nodes); }
    remove() {
        if (this.parentElement) {
            this.parentElement.children = this.parentElement.children.filter(c => c !== this);
        }
    }
    setAttribute(k, v) { this.attributes.set(k, String(v)); }
    hasAttribute(k) { return this.attributes.has(k); }
    removeAttribute(k) { this.attributes.delete(k); }
    focus() { document.activeElement = this; }
    contains(n) { return this === n || this.children.some(c => c.contains?.(n)); }
    matchesSingle(sel) {
        const attr = sel.match(/^(\w*)\[([^\]]+)\]$/);
        if (attr) return (!attr[1] || this.tagName === attr[1].toUpperCase()) && this.attributes.has(attr[2]);
        if (sel.startsWith('#')) return this.id === sel.slice(1);
        if (sel.startsWith('.')) return this.classList.contains(sel.slice(1));
        return this.tagName.toLowerCase() === sel.toLowerCase();
    }
    matchesSelector(sel) {
        return sel.split(',').some(p => this.matchesSingle(p.trim()));
    }
    querySelectorAll(sel) {
        return this.children.flatMap(c => [
            ...(c.matchesSelector?.(sel) ? [c] : []),
            ...(c.querySelectorAll ? c.querySelectorAll(sel) : [])
        ]);
    }
    querySelector(sel) { return this.querySelectorAll(sel)[0] ?? null; }
    closest(sel) {
        for (let cur = this; cur; cur = cur.parentElement) {
            if (cur.matchesSelector?.(sel)) return cur;
        }
        return null;
    }
    addEventListener(type, fn) { (this.eventi[type] ??= []).push(fn); }
    async dispatch(type, ev) {
        for (const fn of this.eventi[type] || []) await fn(ev);
    }
}

function creaRigaAccount({ id = 'opt-1', nome = 'OPT Alfa', stato = 'IN_ATTESA_DI_ATTIVAZIONE', ruolo = 'OPT', conInvito = true, ...altri } = {}) {
    const riga = new FakeNode('article', 'account-row');
    riga.dataset = { id, nome, riferimento: 'OPT-01', ruolo, stato, email: 'opt@picus.test', comune: 'Napoli', ...altri };
    const statoEl = new FakeNode('span', 'status-label');
    statoEl.textContent = stato === 'REVOCATO' ? 'Revocato' : (stato === 'ATTIVO' ? 'Attivo' : 'In attesa di attivazione');
    const btnRevoca = new FakeNode('button');
    btnRevoca.setAttribute(ruolo === 'OPT' ? 'data-revoca-opt' : 'data-revoca-operatore', '');
    btnRevoca.textContent = stato === 'REVOCATO' ? 'Revocato' : 'Revoca';
    btnRevoca.disabled = stato === 'REVOCATO';
    const dettaglio = new FakeNode('button');
    dettaglio.setAttribute('data-dettaglio-account', '');
    dettaglio.textContent = 'Dettaglio';
    riga.append(dettaglio);
    riga.append(statoEl);
    if (conInvito && stato === 'IN_ATTESA_DI_ATTIVAZIONE') {
        const btnInvito = new FakeNode('button');
        btnInvito.setAttribute('data-reinvia-invito', '');
        btnInvito.textContent = 'Reinvia invito';
        riga.append(btnInvito);
    }
    riga.append(btnRevoca);
    if (stato === 'REVOCATO') {
        const btnRiattiva = new FakeNode('button');
        btnRiattiva.setAttribute('data-riattiva', '');
        btnRiattiva.textContent = 'Riattiva';
        riga.append(btnRiattiva);
    }
    return riga;
}

function setupBancoAccount(t, fetchHandler, { righe = [{}], ...opzioni } = {}) {
    const accountBox = new FakeNode('div');
    accountBox.id = 'account';
    const esitoEl = new FakeNode('p');
    accountBox.append(...righe.map(creaRigaAccount));

    const dettaglio = new FakeNode('dialog');
    dettaglio.id = 'account-dettaglio';
    dettaglio.open = false;
    dettaglio.showModal = () => { dettaglio.open = true; };
    dettaglio.close = async () => {
        dettaglio.open = false;
        await dettaglio.dispatch('close', {});
    };
    const profilo = Object.fromEntries(['nome', 'ruolo', 'riferimento', 'riferimento-label', 'referente', 'email', 'comune',
        'telefono-referente', 'email-avvisi', 'orari', 'stato', 'esito', 'modifica-email', 'riattiva', 'conservazione',
        'azioni'].map(campo => {
        const nodo = new FakeNode();
        nodo.setAttribute('data-account-' + campo, '');
        dettaglio.append(nodo);
        return [campo, nodo];
    }));
    for (const campo of ['referente', 'telefono-referente', 'email-avvisi', 'orari']) {
        profilo[campo].setAttribute('data-account-voce-opt', '');
    }
    const riattivaScheda = new FakeNode('button');
    riattivaScheda.setAttribute('data-riattiva', '');
    profilo.riattiva.append(riattivaScheda);
    profilo.riattivaScheda = riattivaScheda;

    const titolo = new FakeNode('h2');
    titolo.id = 'account-titolo';

    const snapshots = new Map();
    const doc = {
        activeElement: null,
        addEventListener() {},
        getElementById: id => [accountBox, dettaglio, titolo].find(nodo => nodo.id === id) ?? null,
        createElement: tag => new FakeNode(tag),
        importNode: n => n
    };
    class FakeDOMParser {
        parseFromString(html) {
            const box = new FakeNode('div');
            box.id = 'account';
            for (const cfg of snapshots.get(html) || []) box.append(creaRigaAccount(cfg));
            return { getElementById: id => (id === 'account' ? box : null) };
        }
    }

    const prevDoc = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const prevOpt = Object.getOwnPropertyDescriptor(globalThis, 'Option');
    const prevDomParser = Object.getOwnPropertyDescriptor(globalThis, 'DOMParser');
    Object.defineProperty(globalThis, 'document', { value: doc, configurable: true });
    Object.defineProperty(globalThis, 'Option', {
        value: class extends FakeNode { constructor(t, v) { super('option'); this._text = t; this.value = v; } },
        configurable: true
    });
    Object.defineProperty(globalThis, 'DOMParser', { value: FakeDOMParser, configurable: true });
    t.after(() => {
        if (prevDoc) Object.defineProperty(globalThis, 'document', prevDoc); else delete globalThis.document;
        if (prevOpt) Object.defineProperty(globalThis, 'Option', prevOpt); else delete globalThis.Option;
        if (prevDomParser) Object.defineProperty(globalThis, 'DOMParser', prevDomParser); else delete globalThis.DOMParser;
    });

    t.mock.method(globalThis, 'fetch', fetchHandler);

    const registraSnapshot = (chiave, righe) => {
        snapshots.set(chiave, righe);
        return chiave;
    };

    const rigaCorrente = (id = 'opt-1') => accountBox.querySelectorAll('.account-row').find(r => r.dataset.id === id);

    return import('../../main/resources/static/js/account-banco.js?test=' + Math.random()).then(({ collegaElencoAccountBanco }) => {
        const aggiorna = collegaElencoAccountBanco(accountBox, {
            conferma: opzioni.conferma ?? (() => true),
            aggiornaOfferte: async () => {}
        });
        return { accountBox, dettaglio, profilo, esitoEl, titolo, aggiorna, registraSnapshot, rigaCorrente };
    });
}


const csrf = () => Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
const esitoDi = riga => riga.querySelector('[data-esito-account]');

test('reinvio: l’esito compare sotto la riga, prima in attesa e poi riuscito, e non nel messaggio generale', async t => {
    const risposta = Promise.withResolvers();
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url === '/api/opt/opt-1/reinvia-invito') return risposta.promise;
        throw new Error('URL imprevisto: ' + url);
    });
    const invio = ui.accountBox.dispatch('click', { target: ui.rigaCorrente().querySelector('button[data-reinvia-invito]') });
    await Promise.resolve();
    const esito = esitoDi(ui.rigaCorrente());
    assert.equal(esito.dataset.esito, 'attesa');
    assert.match(esito.textContent, /in corso/);
    assert.equal(esito.attributes.get('role'), 'status');
    assert.equal(ui.rigaCorrente().querySelector('button[data-reinvia-invito]').disabled, true);

    risposta.resolve(Response.json({ messaggio: 'Nuovo link di attivazione inviato via email.' }));
    await invio;
    assert.equal(esito.dataset.esito, 'ok');
    assert.equal(esito.textContent, 'Nuovo link di attivazione inviato via email.');
    assert.equal(ui.esitoEl.textContent, '', 'il messaggio generale in cima alla pagina resta vuoto');
    assert.equal(ui.rigaCorrente().querySelector('button[data-reinvia-invito]').disabled, false);
});

test('reinvio fallito: errore del server sotto la riga, pulsante di nuovo attivo e esito conservato dopo un refresh', async t => {
    let tentativi = 0;
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url === '/api/opt/opt-1/reinvia-invito') {
            tentativi++;
            return Response.json({ messaggio: 'Invio email di attivazione non riuscito. Verifica la configurazione SMTP e riprova.' }, { status: 502 });
        }
        if (url.startsWith('/banco/dashboard/account?')) return new Response(ui.registraSnapshot('snap', [{ id: 'opt-1' }]));
        throw new Error('URL imprevisto: ' + url);
    });
    await ui.accountBox.dispatch('click', { target: ui.rigaCorrente().querySelector('button[data-reinvia-invito]') });
    assert.equal(esitoDi(ui.rigaCorrente()).dataset.esito, 'errore');
    assert.match(esitoDi(ui.rigaCorrente()).textContent, /SMTP/);

    await ui.aggiorna();
    const nuova = ui.rigaCorrente();
    assert.equal(esitoDi(nuova).dataset.esito, 'errore', 'l’esito resta sulla riga ricaricata');
    assert.equal(nuova.querySelector('button[data-reinvia-invito]').disabled, false);
    await ui.accountBox.dispatch('click', { target: nuova.querySelector('button[data-reinvia-invito]') });
    assert.equal(tentativi, 2, 'si può riprovare');
});

test('revoca: la conferma descrive l’account, l’annullamento non invia nulla, la conferma invia una sola POST', async t => {
    const richieste = [];
    const conferme = [];
    let risposta = false;
    let letture = 0;
    const ui = await setupBancoAccount(t, async (url, init) => {
        if (url === '/api/auth/csrf') return csrf();
        // Dopo la revoca la pagina mostrata si rilegge dal server, che la riporta già revocata.
        if (url.startsWith('/banco/dashboard/account?')) {
            letture++;
            return new Response(ui.registraSnapshot('revocato', [{ id: 'op-1', nome: 'Mario Bianchi', ruolo: 'OPERATORE', stato: 'REVOCATO' }]));
        }
        richieste.push([url, init?.method]);
        if (url === '/api/operatori/op-1/revoca') return Response.json({ messaggio: 'Accesso revocato' });
        throw new Error('URL imprevisto: ' + url);
    }, { righe: [{ id: 'op-1', nome: 'Mario Bianchi', ruolo: 'OPERATORE', stato: 'ATTIVO' }],
        conferma: dati => { conferme.push(dati); return risposta; } });

    const riga = ui.rigaCorrente('op-1');
    await ui.accountBox.dispatch('click', { target: riga.querySelector('button[data-revoca-operatore]') });
    assert.equal(richieste.length, 0, 'annullando non parte nessuna richiesta');
    assert.equal(conferme[0].pericolo, true);
    assert.match(conferme[0].titolo, /operatore/);
    assert.match(conferme[0].richiesta, /Mario Bianchi/);

    risposta = true;
    await ui.accountBox.dispatch('click', { target: riga.querySelector('button[data-revoca-operatore]') });
    assert.deepEqual(richieste, [['/api/operatori/op-1/revoca', 'POST']]);
    const finale = ui.rigaCorrente('op-1');
    assert.equal(finale.dataset.stato, 'REVOCATO');
    assert.equal(esitoDi(finale).dataset.esito, 'ok');
    assert.equal(document.activeElement, finale.querySelector('button[data-dettaglio-account]'), 'il focus non va perso');

    await new Promise(resolve => setImmediate(resolve));
    const riletta = ui.rigaCorrente('op-1');
    assert.equal(letture, 1, 'la pagina mostrata si rilegge una volta');
    assert.equal(esitoDi(riletta).dataset.esito, 'ok', 'la riga riletta conserva l’esito');
    assert.equal(document.activeElement, riletta.querySelector('button[data-dettaglio-account]'), 'il focus passa alla riga riletta');
});

// La rilettura dopo la revoca arriva quando vuole il server: intanto l'utente può aver spostato il focus.
async function revocaConLetturaLenta(t, righe) {
    const lettura = Promise.withResolvers();
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url === '/api/opt/opt-1/revoca') return Response.json({ messaggio: 'Accesso revocato' });
        if (url.startsWith('/banco/dashboard/account?')) return lettura.promise;
        throw new Error('URL imprevisto: ' + url);
    }, { righe });
    await ui.accountBox.dispatch('click', { target: ui.rigaCorrente().querySelector('button[data-revoca-opt]') });
    assert.equal(document.activeElement, ui.rigaCorrente().querySelector('button[data-dettaglio-account]'));
    const arriva = async snapshot => {
        lettura.resolve(new Response(ui.registraSnapshot('riletta', snapshot)));
        await new Promise(resolve => setImmediate(resolve));
    };
    return { ui, arriva };
}

test('revoca: il focus spostato fuori dall’elenco durante una rilettura lenta resta dove l’ha messo l’utente', async t => {
    const { ui, arriva } = await revocaConLetturaLenta(t, [{ stato: 'ATTIVO' }]);
    const altrove = new FakeNode('button');
    altrove.focus();

    await arriva([{ stato: 'REVOCATO' }]);
    assert.equal(ui.rigaCorrente().dataset.stato, 'REVOCATO', 'la pagina riletta è mostrata');
    assert.equal(document.activeElement, altrove, 'il focus resta sul controllo scelto dall’utente');
});

test('revoca: il focus spostato su un’altra riga durante una rilettura lenta passa a quella riga ricaricata', async t => {
    const { ui, arriva } = await revocaConLetturaLenta(t, [{ stato: 'ATTIVO' }, { id: 'opt-2', nome: 'OPT Beta' }]);
    ui.rigaCorrente('opt-2').querySelector('button[data-reinvia-invito]').focus();

    await arriva([{ stato: 'REVOCATO' }, { id: 'opt-2', nome: 'OPT Beta' }]);
    assert.equal(document.activeElement, ui.rigaCorrente('opt-2').querySelector('button[data-dettaglio-account]'));
});

test('revoca: se un filtro esclude la riga dalla pagina riletta, il focus passa a un controllo stabile dell’elenco', async t => {
    const { ui, arriva } = await revocaConLetturaLenta(t, [{ stato: 'ATTIVO' }, { id: 'opt-2', nome: 'OPT Beta', stato: 'ATTIVO' }]);

    // Con il filtro sugli account attivi la riga revocata non torna nella pagina.
    await arriva([{ id: 'opt-2', nome: 'OPT Beta', stato: 'ATTIVO' }]);
    assert.equal(ui.rigaCorrente('opt-1'), undefined);
    assert.equal(document.activeElement, ui.titolo);
});

test('revoca fallita: errore accanto all’azione, riga ancora attiva e revoca di nuovo possibile', async t => {
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url === '/api/opt/opt-1/revoca') return Response.json({}, { status: 409 });
        throw new Error('URL imprevisto: ' + url);
    }, { righe: [{ stato: 'ATTIVO' }] });
    await ui.accountBox.dispatch('click', { target: ui.rigaCorrente().querySelector('button[data-revoca-opt]') });
    const riga = ui.rigaCorrente();
    assert.equal(riga.dataset.stato, 'ATTIVO');
    assert.equal(esitoDi(riga).dataset.esito, 'errore');
    assert.match(esitoDi(riga).textContent, /Aggiorna la vista/);
    assert.equal(riga.querySelector('button[data-revoca-opt]').disabled, false);
});

test('una nuova azione toglie le conferme delle altre righe ma non i loro errori', async t => {
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url === '/api/opt/opt-1/reinvia-invito') return Response.json({ messaggio: 'Invito reinviato.' });
        if (url === '/api/opt/opt-2/reinvia-invito') return Response.json({ messaggio: 'Server di posta non raggiungibile' }, { status: 502 });
        if (url === '/api/opt/opt-3/reinvia-invito') return Response.json({ messaggio: 'Invito reinviato.' });
        throw new Error('URL imprevisto: ' + url);
    }, { righe: [{ id: 'opt-1' }, { id: 'opt-2', nome: 'OPT Beta' }, { id: 'opt-3', nome: 'OPT Gamma' }] });
    const reinvia = id => ui.accountBox.dispatch('click', { target: ui.rigaCorrente(id).querySelector('button[data-reinvia-invito]') });

    await reinvia('opt-1');
    await reinvia('opt-2');
    assert.equal(esitoDi(ui.rigaCorrente('opt-1')).textContent, '', 'la conferma precedente sparisce');
    assert.equal(esitoDi(ui.rigaCorrente('opt-2')).dataset.esito, 'errore');

    await reinvia('opt-3');
    assert.equal(esitoDi(ui.rigaCorrente('opt-2')).dataset.esito, 'errore', 'l’errore resta finché non si riprova');
    assert.match(esitoDi(ui.rigaCorrente('opt-2')).textContent, /Server di posta/);
    assert.equal(esitoDi(ui.rigaCorrente('opt-3')).dataset.esito, 'ok');
});

test('revoca fallita con un testo del server: si mostra quello, come per il reinvio', async t => {
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url === '/api/opt/opt-1/revoca') return Response.json({ messaggio: 'L’OPT ha richieste in corso' }, { status: 400 });
        throw new Error('URL imprevisto: ' + url);
    }, { righe: [{ stato: 'ATTIVO' }] });
    await ui.accountBox.dispatch('click', { target: ui.rigaCorrente().querySelector('button[data-revoca-opt]') });
    assert.equal(esitoDi(ui.rigaCorrente()).textContent, 'L’OPT ha richieste in corso');
});

test('riattivazione dalla riga: la conferma dice cosa ritrova l’OPT, parte una POST e la riga torna attiva', async t => {
    const richieste = [];
    const conferme = [];
    let letture = 0;
    const ui = await setupBancoAccount(t, async (url, init) => {
        if (url === '/api/auth/csrf') return csrf();
        if (url.startsWith('/banco/dashboard/account?')) {
            letture++;
            return new Response(ui.registraSnapshot('riattivata', [{ stato: 'ATTIVO' }]));
        }
        richieste.push([url, init?.method]);
        if (url === '/api/opt/opt-1/riattiva') {
            return Response.json({ stato: 'ATTIVO', profilo: 'CONSERVATO', messaggio: 'Organizzazione partner riattivata.' });
        }
        throw new Error('URL imprevisto: ' + url);
    }, { righe: [{ stato: 'REVOCATO', conservatoFino: '2031-12-01T10:00:00Z', profiloConservato: 'true' }],
        conferma: dati => { conferme.push(dati); return true; } });

    await ui.accountBox.dispatch('click', { target: ui.rigaCorrente().querySelector('button[data-riattiva]') });

    assert.match(conferme[0].testo, /Profilo conservato fino al 1 dicembre 2031/);
    assert.deepEqual(richieste, [['/api/opt/opt-1/riattiva', 'POST']]);
    const riga = ui.rigaCorrente();
    assert.equal(riga.dataset.stato, 'ATTIVO');
    assert.equal(riga.querySelector('button[data-riattiva]'), null, 'la riga non offre più Riattiva');
    assert.equal(esitoDi(riga).dataset.esito, 'ok');
    assert.equal(esitoDi(riga).textContent, 'Organizzazione partner riattivata.');
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(letture, 1, 'la pagina mostrata si rilegge');
});

test('riattivazione rifiutata: errore del server sulla riga, che resta revocata e si può riprovare', async t => {
    let tentativi = 0;
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url === '/api/operatori/op-1/riattiva') {
            tentativi++;
            return Response.json({ messaggio: 'L’account non è revocato: forse è già stato riattivato. Aggiorna l’elenco.' }, { status: 409 });
        }
        throw new Error('URL imprevisto: ' + url);
    }, { righe: [{ id: 'op-1', nome: 'Mario Bianchi', ruolo: 'OPERATORE', stato: 'REVOCATO' }] });
    const riattiva = () => ui.accountBox.dispatch('click', { target: ui.rigaCorrente('op-1').querySelector('button[data-riattiva]') });

    await riattiva();
    const riga = ui.rigaCorrente('op-1');
    assert.equal(riga.dataset.stato, 'REVOCATO');
    assert.equal(esitoDi(riga).dataset.esito, 'errore');
    assert.match(esitoDi(riga).textContent, /già stato riattivato/);
    assert.equal(riga.querySelector('button[data-riattiva]').disabled, false);
    await riattiva();
    assert.equal(tentativi, 2);
});

test('scheda: referente solo per le OPT, cambio email per le OPT non revocate, Riattiva con la conservazione per le revocate', async t => {
    const ui = await setupBancoAccount(t, async () => { throw new Error('nessuna richiesta'); }, {
        righe: [{ referente: 'Maria Rossi', referenteTelefono: '081 555 0123', referenteEmail: 'maria@opt.test',
            orari: 'lun–ven 9–13', stato: 'ATTIVO' },
            { id: 'opt-2', nome: 'OPT Beta', stato: 'REVOCATO', profiloConservato: 'false' },
            { id: 'op-1', nome: 'Mario Bianchi', ruolo: 'OPERATORE', stato: 'ATTIVO' }]
    });
    const apri = async id => {
        await ui.accountBox.dispatch('click', { target: ui.rigaCorrente(id).querySelector('button[data-dettaglio-account]') });
    };

    await apri('opt-1');
    assert.equal(ui.profilo.referente.textContent, 'Maria Rossi');
    assert.equal(ui.profilo.referente.hidden, false);
    assert.equal(ui.profilo['telefono-referente'].textContent, '081 555 0123');
    assert.equal(ui.profilo['email-avvisi'].textContent, 'maria@opt.test');
    assert.equal(ui.profilo.orari.textContent, 'lun–ven 9–13');
    assert.equal(ui.profilo['modifica-email'].hidden, false);
    assert.equal(ui.profilo.riattiva.hidden, true);
    await ui.dettaglio.close();

    await apri('opt-2');
    assert.equal(ui.profilo.referente.textContent, 'Non indicato');
    assert.equal(ui.profilo['telefono-referente'].textContent, 'Non indicato');
    assert.equal(ui.profilo['email-avvisi'].textContent, 'Quella di accesso',
        'senza email del referente gli avvisi vanno a quella di accesso');
    assert.equal(ui.profilo.orari.textContent, 'Non indicati');
    assert.equal(ui.profilo['modifica-email'].hidden, true, 'l’email di un’OPT revocata non si cambia');
    assert.equal(ui.profilo.riattiva.hidden, false);
    assert.match(ui.profilo.conservazione.textContent, /sede, orari, foto e referente vuoti/);
    await ui.dettaglio.close();

    await apri('op-1');
    assert.deepEqual(['referente', 'telefono-referente', 'email-avvisi', 'orari'].map(campo => ui.profilo[campo].hidden),
        [true, true, true, true]);
    assert.equal(ui.profilo.azioni.hidden, true, 'un operatore attivo non ha azioni nella scheda');
});

test('riattivazione dalla scheda: l’esito compare anche nella scheda aperta, che mostra il nuovo stato', async t => {
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return csrf();
        if (url.startsWith('/banco/dashboard/account?')) return new Promise(() => {});
        if (url === '/api/operatori/op-1/riattiva') return Response.json({ stato: 'ATTIVO', messaggio: 'Operatore riattivato.' });
        throw new Error('URL imprevisto: ' + url);
    }, { righe: [{ id: 'op-1', nome: 'Mario Bianchi', ruolo: 'OPERATORE', stato: 'REVOCATO' }] });
    await ui.accountBox.dispatch('click', { target: ui.rigaCorrente('op-1').querySelector('button[data-dettaglio-account]') });

    await ui.profilo.riattivaScheda.dispatch('click', {});
    await new Promise(resolve => setImmediate(resolve));

    assert.equal(ui.profilo.stato.textContent, 'Attivo');
    assert.equal(ui.profilo.esito.textContent, 'Operatore riattivato.');
    assert.equal(ui.profilo.esito.dataset.esito, 'ok');
    assert.equal(ui.profilo.riattiva.hidden, true);
});
