import test from 'node:test';
import assert from 'node:assert/strict';
import { renderList, listRow } from '../../main/resources/static/js/list-view.js';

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

function creaRigaAccount({ id = 'opt-1', nome = 'OPT Alfa', stato = 'IN_ATTESA_DI_ATTIVAZIONE', ruolo = 'OPT', conInvito = true } = {}) {
    const riga = new FakeNode('article', 'account-row');
    riga.dataset = { id, nome, riferimento: 'OPT-01', ruolo, stato, email: 'opt@picus.test', comune: 'Napoli' };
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
    return riga;
}

function setupBancoAccount(t, fetchHandler, { righe = [{}] } = {}) {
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
    const profilo = Object.fromEntries(['nome', 'ruolo', 'riferimento', 'riferimento-label', 'email', 'comune', 'stato',
        'modifica-email', 'riattiva', 'azioni'].map(campo => {
        const nodo = new FakeNode();
        nodo.setAttribute('data-account-' + campo, '');
        dettaglio.append(nodo);
        return [campo, nodo];
    }));

    const snapshots = new Map();
    const doc = {
        activeElement: null,
        addEventListener() {},
        getElementById: id => [accountBox, dettaglio].find(nodo => nodo.id === id) ?? null,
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
            esitoEl,
            conferma: () => true,
            aggiornaOfferte: async () => {}
        });
        return { accountBox, dettaglio, profilo, esitoEl, aggiorna, registraSnapshot, rigaCorrente };
    });
}

test('refresh sostituisce la riga prima della conferma della revoca: pulsante resta bloccato in volo e la nuova riga diventa Revocato', async t => {
    const revocaRes = Promise.withResolvers();
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        if (url === '/api/opt/opt-1/revoca') return revocaRes.promise;
        if (url.startsWith('/banco/dashboard/account?')) {
            return new Response(ui.registraSnapshot('snap-attiva', [{ id: 'opt-1', stato: 'IN_ATTESA_DI_ATTIVAZIONE' }]));
        }
        throw new Error('URL imprevisto: ' + url);
    });

    const btnIniziale = ui.rigaCorrente().querySelector('button[data-revoca-opt]');
    const revocaPromise = ui.accountBox.dispatch('click', { target: btnIniziale });
    await Promise.resolve();

    await ui.aggiorna();
    const rigaDopoRefresh = ui.rigaCorrente();
    const btnDopoRefresh = rigaDopoRefresh.querySelector('button[data-revoca-opt]');
    assert.notEqual(btnDopoRefresh, btnIniziale, 'il refresh ha sostituito il nodo della riga');
    assert.equal(btnDopoRefresh.disabled, true, 'il pulsante sulla nuova riga resta disabilitato durante la revoca in volo');

    revocaRes.resolve(Response.json({ messaggio: 'Accesso revocato' }));
    await revocaPromise;

    const rigaFinale = ui.rigaCorrente();
    assert.equal(rigaFinale.dataset.stato, 'REVOCATO');
    assert.equal(rigaFinale.querySelector('.status-label').textContent, 'Revocato');
    assert.equal(rigaFinale.querySelector('button[data-reinvia-invito]'), null);
    assert.equal(rigaFinale.querySelector('button[data-revoca-opt]').textContent, 'Revocato');
    assert.equal(rigaFinale.querySelector('button[data-revoca-opt]').disabled, true);
});

test('una lista priva di dati mostra il suo stato vuoto, una ricerca senza corrispondenze conserva i filtri', async t => {
    await setupBancoAccount(t, async () => { throw new Error('Nessuna richiesta attesa'); });
    const lista = new FakeNode('div');
    const opzioni = { empty: 'Non sono ancora arrivate richieste.', columns: ['Misura', 'Stato'] };
    renderList(lista, [], opzioni);
    assert.equal(lista.querySelector('.list-tools').hidden, true);
    assert.equal(lista.querySelector('.list-state').hidden, true);
    assert.equal(lista.querySelector('.list-columns').hidden, true);
    assert.equal(lista.querySelector('.picus-empty').textContent, opzioni.empty);

    const riga = new FakeNode('article');
    riga.textContent = 'Ascolto';
    renderList(lista, [riga], opzioni);
    assert.equal(lista.querySelector('.list-tools').hidden, true, 'con pochi elementi ricerca e filtri restano nascosti');

    const righe = Array.from({ length: 6 }, (_, i) => {
        const nodo = new FakeNode('article');
        nodo.textContent = 'Ascolto ' + i;
        return nodo;
    });
    const vista = renderList(lista, righe, opzioni);
    vista.search.value = 'inesistente';
    await vista.search.dispatch('input', {});
    assert.equal(lista.querySelector('.list-tools').hidden, false);
    assert.equal(lista.querySelector('.list-state').hidden, false);
    assert.equal(lista.querySelector('.picus-empty').textContent, 'Nessun risultato con questi filtri.');
    assert.equal(vista.reset.hidden, false);
});

test('il riepilogo usa il nome delle voci e mostra un intervallo solo su più pagine', async t => {
    await setupBancoAccount(t, async () => { throw new Error('Nessuna richiesta attesa'); });
    const lista = new FakeNode('div');
    lista.dataset = { listName: 'richiesta', listNamePlural: 'richieste' };
    const righe = Array.from({ length: 12 }, (_, i) => listRow(new FakeNode('article'), { text: `Pratica ${i + 1}` }));

    const vista = renderList(lista, righe.slice(0, 3));
    assert.equal(vista.summary.textContent, '3 richieste');
    assert.equal(vista.summary.attributes.get('role'), 'status');
    vista.search.value = 'Pratica 1';
    await vista.search.dispatch('input', {});
    assert.equal(vista.summary.textContent, '1 richiesta · 3 totali');

    await vista.reset.dispatch('click', {});
    renderList(lista, righe);
    assert.equal(vista.summary.textContent, '1–10 di 12 richieste');
    await vista.next.dispatch('click', {});
    assert.equal(vista.summary.textContent, '11–12 di 12 richieste');
    vista.search.value = 'Pratica 12';
    await vista.search.dispatch('input', {});
    assert.equal(vista.summary.textContent, '1 richiesta · 12 totali');
    assert.equal(vista.pager.hidden, true);
});

test('il dettaglio di una OPT segue lo stato aggiornato e restituisce il focus alla riga corrente', async t => {
    const ui = await setupBancoAccount(t, async url => {
        if (url.startsWith('/banco/dashboard/account?')) return new Response(ui.registraSnapshot('revocata', [{ stato: 'REVOCATO' }]));
        throw new Error('URL imprevisto: ' + url);
    });
    const apri = ui.rigaCorrente().querySelector('button[data-dettaglio-account]');
    await ui.accountBox.dispatch('click', { target: apri });

    assert.equal(ui.dettaglio.open, true);
    assert.equal(document.activeElement, ui.profilo.nome);
    assert.equal(ui.profilo.nome.textContent, 'OPT Alfa');
    assert.equal(ui.profilo.email.textContent, 'opt@picus.test');
    assert.equal(ui.profilo['modifica-email'].hidden, false);
    assert.equal(ui.profilo.riattiva.hidden, true);

    await ui.aggiorna();
    assert.equal(ui.profilo.stato.textContent, 'Revocato');
    assert.equal(ui.profilo.riattiva.hidden, false);
    assert.equal(ui.rigaCorrente().querySelector('button[data-revoca-opt]').hidden, true);

    await ui.dettaglio.close();
    assert.notEqual(document.activeElement, apri);
    assert.equal(document.activeElement, ui.rigaCorrente().querySelector('button[data-dettaglio-account]'));
});

test('la lista delle richieste ripristina ricerca, filtro, ordinamento e pagina dopo aver riaperto la vista', async t => {
    await setupBancoAccount(t, async () => { throw new Error('Nessuna richiesta attesa'); });
    const memoria = new Map();
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
    Object.defineProperty(globalThis, 'sessionStorage', {
        configurable: true,
        value: { getItem: chiave => memoria.get(chiave) ?? null, setItem: (chiave, stato) => memoria.set(chiave, stato) }
    });
    t.after(() => {
        if (precedente) Object.defineProperty(globalThis, 'sessionStorage', precedente);
        else delete globalThis.sessionStorage;
    });
    const righe = Array.from({ length: 18 }, (_, i) =>
        listRow(new FakeNode('article'), { text: 'Ascolto ' + i, filters: { stato: 'CREATA' }, data: i }));
    const opzioni = {
        stateKey: 'test-coda', filters: [{ key: 'stato', label: 'Stato' }],
        sort: { initial: 'meno-recenti', options: [{ value: 'meno-recenti' }, { value: 'recenti' }],
            compare: (a, b, ordine) => (a - b) * (ordine === 'recenti' ? -1 : 1) }
    };

    const vista = renderList(new FakeNode('div'), righe, opzioni);
    vista.search.value = 'Ascolto';
    await vista.search.dispatch('input', {});
    const filtro = vista.filterControls.get('stato');
    filtro.value = 'CREATA';
    await filtro.dispatch('change', {});
    vista.sort.value = 'recenti';
    await vista.sort.dispatch('change', {});
    await vista.next.dispatch('click', {});

    const ripristinata = renderList(new FakeNode('div'), righe, opzioni);
    assert.equal(ripristinata.search.value, 'Ascolto');
    assert.equal(ripristinata.filters.stato, 'CREATA');
    assert.equal(ripristinata.sort.value, 'recenti');
    assert.equal(ripristinata.pageLabel.textContent, 'Pagina 2 di 2');
});

test('refresh tardivo con snapshot precedente arriva dopo il successo della revoca: account resta Revocato e senza Reinvia invito', async t => {
    const refreshDeferred = Promise.withResolvers();
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        if (url === '/api/opt/opt-1/revoca') return Response.json({ messaggio: 'Accesso revocato' });
        if (url.startsWith('/banco/dashboard/account?')) {
            // Anche la rilettura chiesta dopo la revoca riceve lo stato precedente, come un server in ritardo.
            await refreshDeferred.promise;
            return new Response(ui.registraSnapshot('snap-vecchio', [{ id: 'opt-1', stato: 'IN_ATTESA_DI_ATTIVAZIONE' }]));
        }
        throw new Error('URL imprevisto: ' + url);
    });

    const refreshInVolo = ui.aggiorna();
    const btn = ui.rigaCorrente().querySelector('button[data-revoca-opt]');
    await ui.accountBox.dispatch('click', { target: btn });
    assert.equal(ui.rigaCorrente().dataset.stato, 'REVOCATO');

    refreshDeferred.resolve();
    await refreshInVolo;
    await new Promise(resolve => setImmediate(resolve));

    const rigaFinale = ui.rigaCorrente();
    assert.equal(rigaFinale.dataset.stato, 'REVOCATO');
    assert.equal(rigaFinale.querySelector('.status-label').textContent, 'Revocato');
    assert.equal(rigaFinale.querySelector('button[data-reinvia-invito]'), null);
    assert.equal(rigaFinale.querySelector('button[data-revoca-opt]').textContent, 'Revocato');
    assert.equal(rigaFinale.querySelector('button[data-revoca-opt]').disabled, true);
});

test('revoca fallita durante un refresh riabilita il pulsante sulla riga corrente per consentire un nuovo tentativo', async t => {
    const revocaRes = Promise.withResolvers();
    const ui = await setupBancoAccount(t, async url => {
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        if (url === '/api/opt/opt-1/revoca') return revocaRes.promise;
        if (url.startsWith('/banco/dashboard/account?')) {
            return new Response(ui.registraSnapshot('snap-attiva', [{ id: 'opt-1', stato: 'ATTIVO' }]));
        }
        throw new Error('URL imprevisto: ' + url);
    });

    const btnIniziale = ui.rigaCorrente().querySelector('button[data-revoca-opt]');
    const revocaPromise = ui.accountBox.dispatch('click', { target: btnIniziale });
    await Promise.resolve();

    await ui.aggiorna();
    const btnSostituito = ui.rigaCorrente().querySelector('button[data-revoca-opt]');
    assert.equal(btnSostituito.disabled, true);

    revocaRes.resolve(Response.json({ messaggio: 'Errore temporaneo' }, { status: 503 }));
    await revocaPromise;

    const rigaCorrente = ui.rigaCorrente();
    const btnCorrente = rigaCorrente.querySelector('button[data-revoca-opt]');
    assert.equal(rigaCorrente.dataset.stato, 'ATTIVO');
    assert.equal(btnCorrente.disabled, false);
    assert.equal(btnCorrente.textContent, 'Revoca');
});

test('ricerca e filtri degli account chiedono al server la pagina filtrata, che aggiorna anche i conteggi di tutti gli account', async t => {
    const indirizzi = [];
    const ui = await setupBancoAccount(t, async url => {
        indirizzi.push(url);
        return new Response('pagina-filtrata');
    });
    // Il server risponde con la seconda pagina dei risultati e i conteggi per stato di tutti gli account.
    Object.defineProperty(globalThis, 'DOMParser', {
        configurable: true,
        value: class {
            parseFromString() {
                const box = new FakeNode('div');
                box.id = 'account';
                box.dataset = { pagina: '1', dimensione: '20', totale: '21', accountAttivo: '7',
                    accountInAttesaDiAttivazione: '2', accountRevocato: '12' };
                box.append(creaRigaAccount({ id: 'opt-21', nome: 'OPT Ventuno', stato: 'REVOCATO' }));
                return { getElementById: id => (id === 'account' ? box : null) };
            }
        }
    });

    ui.accountBox.querySelector('input').value = ' ventuno ';
    const [ruolo, stato] = ui.accountBox.querySelectorAll('select');
    ruolo.value = 'OPT';
    stato.value = 'REVOCATO';
    await stato.dispatch('change', {});

    assert.deepEqual(indirizzi, ['/banco/dashboard/account?pagina=0&testo=ventuno&ruolo=OPT&stato=REVOCATO']);
    assert.deepEqual(ui.accountBox.querySelectorAll('.account-row').map(riga => riga.dataset.id), ['opt-21']);
    assert.equal(ui.rigaCorrente('opt-21').querySelector('button[data-revoca-opt]').hidden, true);
    assert.equal(ui.accountBox.querySelector('.picus-meta').textContent, 'Pagina 2 di 2');
    assert.deepEqual([ui.accountBox.dataset.accountAttivo, ui.accountBox.dataset.accountInAttesaDiAttivazione,
        ui.accountBox.dataset.accountRevocato], ['7', '2', '12']);
});
