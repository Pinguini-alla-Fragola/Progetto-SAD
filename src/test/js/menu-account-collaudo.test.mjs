/**
 * Test di unità della #381 sul comportamento del menu dell'account nel browser (story #378, criteri 1, 4 e 7): uscita
 * dal menu, chiusura della sessione con ritorno alla pagina di accesso, pannello agganciato al cerchio su telefono,
 * tablet e computer, foto dell'OPT con le iniziali come ripiego. I casi di tema e aspetto già coperti da
 * menu-account.test.mjs non sono ripetuti; qui si aggiungono solo i casi limite che lì mancano.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaInterfaccia, collegaMenuAccount, API_TEMA } from '../../main/resources/static/js/menu-account.js';
import { collegaPannelloTestata } from '../../main/resources/static/js/pannello-testata.js';
import { esci } from '../../main/resources/static/js/area-client.js';

const attendi = () => new Promise(setImmediate);

/** Il pannello del menu con la riga dell'esito, il pulsante Esci e un gruppo di tema e aspetto vuoto. */
function pannelloMenu() {
    const pannello = new NodoFinto('div', { id: 'menu-account' });
    pannello.ownerDocument = { querySelector: () => null };
    const gruppo = new NodoFinto('div');
    gruppo.dataset.interfaccia = '';
    const esito = new NodoFinto('p');
    esito.dataset.esitoMenu = '';
    const uscita = new NodoFinto('button');
    uscita.dataset.esci = '';
    pannello.append(gruppo, esito, uscita);
    const radice = new NodoFinto('html');
    Object.assign(radice.dataset, { tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'CHIARO' });
    return { pannello, gruppo, esito, uscita, radice };
}

function documento({ pannello, radice }, foto = []) {
    return {
        documentElement: radice,
        getElementById: id => (id === pannello.id ? pannello : null),
        querySelectorAll: selettore => (selettore.includes('data-foto-account') ? foto : [])
    };
}

// CA-07: Esci dal menu

test('#381 Esci: il pulsante si disattiva subito e chiede l’uscita una volta sola', async () => {
    const menu = pannelloMenu();
    let uscite = 0;
    let chiudi;
    collegaMenuAccount(documento(menu), {
        salva: async () => {}, finestra: {},
        esci: () => { uscite += 1; return new Promise(risolvi => { chiudi = risolvi; }); }
    });

    const clic = menu.uscita.dispatch('click');
    assert.equal(menu.uscita.disabled, true);
    assert.equal(uscite, 1);
    assert.equal(menu.esito.textContent, '');
    chiudi();
    await clic;
});

test('#381 Esci: se l’uscita non riesce il motivo compare nel menu e si può riprovare', async () => {
    const menu = pannelloMenu();
    menu.esito.textContent = 'Scelta non salvata. motivo precedente';
    let tentativi = 0;
    collegaMenuAccount(documento(menu), {
        salva: async () => {}, finestra: {},
        esci: async () => {
            tentativi += 1;
            if (tentativi === 1) throw new Error('Operazione non riuscita. Riprova tra poco.');
        }
    });

    await menu.uscita.dispatch('click');
    assert.equal(menu.esito.textContent, 'Operazione non riuscita. Riprova tra poco.');
    assert.equal(menu.uscita.disabled, false);

    await menu.uscita.dispatch('click');
    assert.equal(tentativi, 2);
    assert.equal(menu.esito.textContent, '', 'un nuovo tentativo cancella il motivo precedente');
});

// CA-07: chiusura della sessione e ritorno alla pagina di accesso

function serverDiProva(t, statoLogout) {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        chiamate.push({ url, metodo: opzioni.method ?? 'GET', intestazioni: opzioni.headers ?? {} });
        if (url.endsWith('/api/auth/csrf')) {
            return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'token-di-prova' });
        }
        return new Response(statoLogout === 204 ? null : '{}', {
            status: statoLogout, headers: { 'Content-Type': 'application/json' }
        });
    });
    const pagine = [];
    globalThis.location = { assign: indirizzo => pagine.push(indirizzo) };
    t.after(() => { delete globalThis.location; });
    return { chiamate, pagine };
}

test('#381 esci: chiude la sessione con POST protetto da CSRF e torna alla pagina di accesso', async t => {
    const { chiamate, pagine } = serverDiProva(t, 204);

    await esci();

    const logout = chiamate.find(c => c.url === '/api/auth/logout');
    assert.equal(logout.metodo, 'POST');
    assert.equal(logout.intestazioni['X-CSRF-TOKEN'], 'token-di-prova');
    assert.deepEqual(pagine, ['/login?logout']);
});

test('#381 esci: con la sessione già scaduta (401) si torna comunque alla pagina di accesso', async t => {
    const { pagine } = serverDiProva(t, 401);

    await esci();

    assert.deepEqual(pagine, ['/login?logout']);
});

for (const stato of [403, 500, 503]) {
    test(`#381 esci: se il server risponde ${stato} la pagina non cambia e l’errore arriva al menu`, async t => {
        const { pagine } = serverDiProva(t, stato);

        await assert.rejects(esci(), errore => errore.stato === stato);
        assert.deepEqual(pagine, []);
    });
}

// CA-01: pannello agganciato al cerchio

function finestraFinta(larghezza) {
    const ascoltatori = {};
    const fotogrammi = [];
    return {
        innerWidth: larghezza,
        ascoltatori,
        fotogrammi,
        addEventListener: (tipo, fn) => { (ascoltatori[tipo] ??= new Set()).add(fn); },
        removeEventListener: (tipo, fn) => { ascoltatori[tipo]?.delete(fn); },
        requestAnimationFrame: fn => { fotogrammi.push(fn); return fotogrammi.length; },
        eseguiFotogrammi() { fotogrammi.splice(0).forEach(fn => fn()); }
    };
}

function pannelloAgganciato(riquadro) {
    const pulsante = new NodoFinto('button');
    pulsante.getBoundingClientRect = () => riquadro;
    const pannello = new NodoFinto('div', { id: 'menu-account' });
    pannello.ownerDocument = {
        querySelector: selettore => (selettore === '[popovertarget="menu-account"]' ? pulsante : null)
    };
    const stile = new Map();
    pannello.style = { setProperty: (nome, valore) => stile.set(nome, valore) };
    let chiuso = 0;
    pannello.hidePopover = () => { chiuso += 1; };
    return { pannello, pulsante, stile, chiusure: () => chiuso };
}

for (const [dispositivo, larghezza, riquadro] of [
    ['telefono', 390, { bottom: 56.4, right: 382 }],
    ['tablet', 768, { bottom: 64, right: 752.6 }],
    ['computer', 1440, { bottom: 72, right: 1416 }]
]) {
    test(`#381 pannello su ${dispositivo}: all’apertura si aggancia sotto il cerchio, allineato al bordo destro`,
        () => {
            const finestra = finestraFinta(larghezza);
            const { pannello, stile } = pannelloAgganciato(riquadro);
            collegaPannelloTestata(pannello, finestra);

            pannello.dispatchEvent({ type: 'beforetoggle', newState: 'open' });

            assert.equal(stile.get('--pannello-sopra'), `${Math.round(riquadro.bottom)}px`);
            assert.equal(stile.get('--pannello-destra'), `${Math.round(larghezza - riquadro.right)}px`);
        });
}

test('#381 pannello: mentre è aperto segue scorrimento e ridimensionamento, una volta per fotogramma', () => {
    const finestra = finestraFinta(800);
    const { pannello, pulsante, stile } = pannelloAgganciato({ bottom: 60, right: 780 });
    collegaPannelloTestata(pannello, finestra);
    pannello.dispatchEvent({ type: 'beforetoggle', newState: 'open' });

    pulsante.getBoundingClientRect = () => ({ bottom: 40, right: 500 });
    finestra.innerWidth = 520;
    for (const fn of finestra.ascoltatori.scroll) fn();
    for (const fn of finestra.ascoltatori.resize) fn();
    for (const fn of finestra.ascoltatori.scroll) fn();

    assert.equal(finestra.fotogrammi.length, 1, 'più eventi nello stesso fotogramma: un solo ricalcolo');
    finestra.eseguiFotogrammi();
    assert.equal(stile.get('--pannello-sopra'), '40px');
    assert.equal(stile.get('--pannello-destra'), '20px');
});

test('#381 pannello: chiuso smette di ascoltare la finestra', () => {
    const finestra = finestraFinta(800);
    const { pannello } = pannelloAgganciato({ bottom: 60, right: 780 });
    collegaPannelloTestata(pannello, finestra);

    pannello.dispatchEvent({ type: 'beforetoggle', newState: 'open' });
    assert.equal(finestra.ascoltatori.scroll.size, 1);
    assert.equal(finestra.ascoltatori.resize.size, 1);
    pannello.dispatchEvent({ type: 'beforetoggle', newState: 'closed' });
    assert.equal(finestra.ascoltatori.scroll.size, 0);
    assert.equal(finestra.ascoltatori.resize.size, 0);
});

test('#381 pannello: scegliere un collegamento lo chiude, un clic su tema, aspetto o testo no', () => {
    const { pannello, chiusure } = pannelloAgganciato({ bottom: 60, right: 780 });
    collegaPannelloTestata(pannello, finestraFinta(800));

    pannello.dispatchEvent({ type: 'click', target: { closest: selettore => (selettore === 'a[href]' ? {} : null) } });
    assert.equal(chiusure(), 1);
    pannello.dispatchEvent({ type: 'click', target: { closest: () => null } });
    pannello.dispatchEvent({ type: 'click', target: {} });
    assert.equal(chiusure(), 1);
});

test('#381 pannello: senza il pulsante che lo apre non si collega e non fallisce', () => {
    const pannello = new NodoFinto('div', { id: 'menu-account' });
    pannello.ownerDocument = { querySelector: () => null };

    assert.doesNotThrow(() => collegaPannelloTestata(pannello, finestraFinta(800)));
    assert.equal(pannello.eventi.beforetoggle, undefined);
});

// CA-01: foto dell'OPT nel cerchio

function foto({ completa, larghezza }) {
    const immagine = new NodoFinto('img');
    immagine.complete = completa;
    immagine.naturalWidth = larghezza;
    return immagine;
}

test('#381 foto: una foto caricata resta visibile, una non caricabile lascia il posto alle iniziali', () => {
    const buona = foto({ completa: true, larghezza: 80 });
    const rotta = foto({ completa: true, larghezza: 0 });
    const inCarico = foto({ completa: false, larghezza: 0 });

    collegaMenuAccount(documento(pannelloMenu(), [buona, rotta, inCarico]), { salva: async () => {}, finestra: {} });

    assert.equal(buona.hidden, false);
    assert.equal(rotta.hidden, true);
    assert.equal(inCarico.hidden, false, 'una foto ancora in caricamento non si nasconde in anticipo');
    inCarico.naturalWidth = 0;
    inCarico.complete = true;
    inCarico.dispatchEvent({ type: 'error' });
    assert.equal(inCarico.hidden, true);
});

// CA-04: casi limite di tema e aspetto non coperti altrove

test('#381 tema: l’API del menu è quella dell’account della sessione, senza identificativi nel percorso', () => {
    assert.equal(API_TEMA, '/api/account/tema');
    assert.doesNotMatch(API_TEMA, /[0-9a-f]{8}-[0-9a-f]{4}/i);
});

test('#381 tema: scegliere di nuovo la voce già selezionata salva la stessa coppia, senza cambiare la pagina',
    async () => {
        const radice = new NodoFinto('html');
        Object.assign(radice.dataset, { tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' });
        const gruppo = new NodoFinto('div');
        const campo = new NodoFinto('input');
        campo.dataset.scelta = 'aspetto';
        campo.value = 'SCURO';
        gruppo.append(campo);
        const salvate = [];
        collegaInterfaccia(gruppo, radice, new NodoFinto('p'), async scelta => { salvate.push(scelta); });

        gruppo.dispatchEvent({ type: 'change', target: campo });
        await attendi();

        assert.deepEqual(salvate, [{ tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' }]);
        assert.deepEqual({ ...radice.dataset }, { tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' });
    });

test('#381 tema: un rifiuto del server per un valore sconosciuto riporta la scelta salvata con il suo messaggio',
    async () => {
        const radice = new NodoFinto('html');
        Object.assign(radice.dataset, { tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'CHIARO' });
        const gruppo = new NodoFinto('div');
        const voci = ['PINGUINI_ALLA_FRAGOLA', 'VERDE'].map(valore => {
            const campo = new NodoFinto('input');
            campo.dataset.scelta = 'tema';
            campo.value = valore;
            campo.checked = valore === 'PINGUINI_ALLA_FRAGOLA';
            return campo;
        });
        gruppo.append(...voci);
        const esito = new NodoFinto('p');
        collegaInterfaccia(gruppo, radice, esito, async () => {
            throw new Error('Scegli uno dei temi disponibili.');
        });

        voci[0].checked = false;
        voci[1].checked = true;
        gruppo.dispatchEvent({ type: 'change', target: voci[1] });
        assert.equal(radice.dataset.tema, 'VERDE', 'la scelta si vede subito, prima della risposta');
        await attendi();

        assert.equal(radice.dataset.tema, 'PINGUINI_ALLA_FRAGOLA');
        assert.deepEqual(voci.map(v => v.checked), [true, false]);
        assert.equal(esito.textContent, 'Scelta non salvata. Scegli uno dei temi disponibili.');
    });
